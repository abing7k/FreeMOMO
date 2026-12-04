package com.freemomo.core.audio

import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

enum class PronunciationAccent { US, UK }

data class PronunciationVoice(val accent: PronunciationAccent, val male: Boolean = false) {
    internal val id: String
        get() = when (accent) {
            PronunciationAccent.US -> if (male) "lucas" else "freya"
            PronunciationAccent.UK -> if (male) "bm_george" else "bf_emma"
        }
}

@Singleton
class OfflineSpeechEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Mutex()
    private var tts: TextToSpeech? = null
    private var loadedAccent: PronunciationAccent? = null

    suspend fun synthesize(text: String, voice: PronunciationVoice): File? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (text.isBlank() || text.length > MAX_INPUT_LENGTH) return@withLock null
            currentCoroutineContext().ensureActive()

            val directory = File(context.cacheDir, AUDIO_CACHE_DIR)
            check(directory.isDirectory || directory.mkdirs())
            val cacheKey = MessageDigest.getInstance("SHA-256")
                .digest("v2|${voice.accent}|${voice.id}|${text.trim()}".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val cached = File(directory, "$cacheKey.wav")
            if (cached.length() > WAV_HEADER_BYTES) {
                cached.setLastModified(System.currentTimeMillis())
                return@withLock cached
            }

            val engine = engine(voice)
            currentCoroutineContext().ensureActive()
            val result = engine.synthesizeAsync(text.trim(), SynthesisOptions(voiceId = voice.id))
            currentCoroutineContext().ensureActive()
            if (result.samples.isEmpty() || result.sampleRateHz <= 0) return@withLock null

            val temporary = File.createTempFile("speech-", ".tmp", directory)
            try {
                writeWav(temporary, result.samples, result.sampleRateHz)
                check(temporary.renameTo(cached)) { "Could not commit synthesized audio" }
                pruneCache(directory, cached)
                Log.d(TAG, "Generated ${voice.id} audio (${result.sampleRateHz} Hz, ${text.length} chars)")
                cached
            } finally {
                temporary.delete()
            }
        }
    }

    suspend fun prewarm(texts: List<String>, voice: PronunciationVoice) {
        cleanupCache()
        texts.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(MAX_PREFETCH_ITEMS)
            .forEach { text ->
                currentCoroutineContext().ensureActive()
                runCatching { synthesize(text, voice) }
                    .onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        Log.d(TAG, "Skipping pre-generated audio", error)
                    }
            }
    }

    private suspend fun cleanupCache() = withContext(Dispatchers.IO) {
        lock.withLock {
            val directory = File(context.cacheDir, AUDIO_CACHE_DIR)
            if (directory.isDirectory) pruneCache(directory, null)
        }
    }

    private fun engine(voice: PronunciationVoice): TextToSpeech {
        tts?.takeIf { loadedAccent == voice.accent }?.let { return it }
        tts?.close()
        tts = null
        loadedAccent = null
        val model = ensureModelFile(voice.accent)
        return TextToSpeech.create(
            TextToSpeechOptions(
                baseOptions = BaseOptions.builder()
                    .setModelAssetPath(model.absolutePath)
                    .setDelegate(Delegate.CPU)
                    .build(),
                defaultVoiceId = voice.id,
                cacheDir = File(context.cacheDir, "speech-runtime/${voice.accent.name}").apply { mkdirs() }.absolutePath
            )
        ).also {
            tts = it
            loadedAccent = voice.accent
        }
    }

    private fun ensureModelFile(accent: PronunciationAccent): File {
        val (asset, size) = when (accent) {
            PronunciationAccent.US -> "phonon_int8.litertlm" to 87_205_888L
            PronunciationAccent.UK -> "kokoro_int8_fp16.litertlm" to 294_783_298L
        }
        val model = File(context.filesDir, asset)
        if (model.isFile && model.length() == size) return model

        val partial = File(context.filesDir, "$asset.part")
        try {
            context.assets.open(asset).use { input -> partial.outputStream().use(input::copyTo) }
            check(partial.length() == size) { "Speech model asset is incomplete" }
            check(partial.renameTo(model)) { "Could not install speech model" }
        } finally {
            partial.delete()
        }
        return model
    }

    private fun writeWav(file: File, samples: FloatArray, sampleRate: Int) {
        val pcmBytes = samples.size * Short.SIZE_BYTES
        DataOutputStream(BufferedOutputStream(file.outputStream())).use { output ->
            output.writeBytes("RIFF")
            output.writeInt(Integer.reverseBytes(36 + pcmBytes))
            output.writeBytes("WAVEfmt ")
            output.writeInt(Integer.reverseBytes(16))
            output.writeShort(java.lang.Short.reverseBytes(1.toShort()).toInt())
            output.writeShort(java.lang.Short.reverseBytes(1.toShort()).toInt())
            output.writeInt(Integer.reverseBytes(sampleRate))
            output.writeInt(Integer.reverseBytes(sampleRate * Short.SIZE_BYTES))
            output.writeShort(java.lang.Short.reverseBytes(Short.SIZE_BYTES.toShort()).toInt())
            output.writeShort(java.lang.Short.reverseBytes(16.toShort()).toInt())
            output.writeBytes("data")
            output.writeInt(Integer.reverseBytes(pcmBytes))
            samples.forEach { sample ->
                val pcm = (sample.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                output.writeShort(java.lang.Short.reverseBytes(pcm).toInt())
            }
        }
    }

    private fun pruneCache(directory: File, keep: File?) {
        val now = System.currentTimeMillis()
        directory.listFiles { file -> file.extension == "wav" }.orEmpty()
            .filter { it != keep && now - it.lastModified() > MAX_CACHE_AGE_MS }
            .forEach(File::delete)
        directory.listFiles { file -> file.extension == "tmp" && now - file.lastModified() > MAX_TEMP_AGE_MS }
            .orEmpty().forEach(File::delete)

        val cachedFiles = directory.listFiles { file -> file.extension == "wav" }.orEmpty()
            .sortedByDescending(File::lastModified)
        var totalBytes = cachedFiles.sumOf(File::length)
        cachedFiles.forEach { file ->
            if (totalBytes > AUDIO_CACHE_BYTES && file != keep) {
                totalBytes -= file.length()
                file.delete()
            }
        }
    }

    companion object {
        const val DISPLAY_NAME = "Phonon 31M / Kokoro-82M"
        private const val TAG = "FreeMomoSpeech"
        private const val AUDIO_CACHE_DIR = "phonon-audio"
        private const val MAX_INPUT_LENGTH = 1_000
        private const val MAX_PREFETCH_ITEMS = 6
        private const val WAV_HEADER_BYTES = 44L
        private const val AUDIO_CACHE_BYTES = 32L * 1024 * 1024
        private const val MAX_CACHE_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val MAX_TEMP_AGE_MS = 24L * 60 * 60 * 1000
    }
}
