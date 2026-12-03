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
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PhononSpeechEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Mutex()
    private var tts: TextToSpeech? = null

    suspend fun synthesize(text: String, accent: PronunciationAccent): File? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (text.isBlank() || text.length > MAX_INPUT_LENGTH) return@withLock null
            currentCoroutineContext().ensureActive()

            val directory = File(context.cacheDir, AUDIO_CACHE_DIR)
            check(directory.isDirectory || directory.mkdirs())
            val cacheKey = MessageDigest.getInstance("SHA-256")
                .digest(text.trim().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val cached = File(directory, "$cacheKey.wav")
            if (cached.length() > WAV_HEADER_BYTES) {
                cached.setLastModified(System.currentTimeMillis())
                return@withLock cached
            }

            val model = ensureModelFile()
            val engine = engine(model)
            currentCoroutineContext().ensureActive()
            val result = engine.synthesizeAsync(text.trim(), SynthesisOptions(voiceId = VOICE_ID))
            currentCoroutineContext().ensureActive()
            if (result.samples.isEmpty() || result.sampleRateHz <= 0) return@withLock null

            val temporary = File.createTempFile("phonon-", ".tmp", directory)
            try {
                writeWav(temporary, result.samples, result.sampleRateHz)
                check(temporary.renameTo(cached)) { "Could not commit synthesized audio" }
                pruneCache(directory, cached)
                Log.d(TAG, "Generated Phonon audio (${result.sampleRateHz} Hz, ${text.length} chars)")
                cached
            } finally {
                temporary.delete()
            }
        }
    }

    suspend fun prewarm(texts: List<String>, accent: PronunciationAccent) {
        cleanupCache()
        texts.asSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .take(MAX_PREFETCH_ITEMS)
            .forEach { text ->
                currentCoroutineContext().ensureActive()
                runCatching { synthesize(text, accent) }
                    .onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        Log.d(TAG, "Skipping pre-generated Phonon audio", error)
                    }
            }
    }

    private suspend fun cleanupCache() = withContext(Dispatchers.IO) {
        lock.withLock {
            val directory = File(context.cacheDir, AUDIO_CACHE_DIR)
            if (directory.isDirectory) pruneCache(directory, null)
        }
    }

    private fun engine(model: File): TextToSpeech = tts ?: TextToSpeech.create(
        TextToSpeechOptions(
            baseOptions = BaseOptions.builder()
                .setModelAssetPath(model.absolutePath)
                .setDelegate(Delegate.CPU)
                .build(),
            defaultVoiceId = VOICE_ID,
            speakingRate = 1f,
            cacheDir = File(context.cacheDir, RUNTIME_CACHE_DIR).apply { mkdirs() }.absolutePath
        )
    ).also { tts = it }

    private fun ensureModelFile(): File {
        val model = File(context.filesDir, MODEL_FILE)
        if (model.isFile && model.length() > MIN_MODEL_BYTES) return model

        val partial = File(context.filesDir, "$MODEL_FILE.part")
        try {
            context.assets.open(MODEL_FILE).use { input -> partial.outputStream().use(input::copyTo) }
            check(partial.length() > MIN_MODEL_BYTES) { "Phonon model asset is incomplete" }
            check(partial.renameTo(model)) { "Could not install Phonon model" }
        } finally {
            partial.delete()
        }
        return model
    }

    private fun writeWav(file: File, samples: FloatArray, sampleRate: Int) {
        val pcmBytes = samples.size * Short.SIZE_BYTES
        FileOutputStream(file).use { fileOutput ->
            DataOutputStream(fileOutput).use { output ->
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
        const val DISPLAY_NAME = "Phonon 31M · LiteRT INT8"
        private const val TAG = "FreeMomoPhonon"
        private const val MODEL_FILE = "phonon_int8.litertlm"
        private const val VOICE_ID = "freya"
        private const val AUDIO_CACHE_DIR = "phonon-audio"
        private const val RUNTIME_CACHE_DIR = "phonon-runtime"
        private const val MAX_INPUT_LENGTH = 1_000
        private const val MAX_PREFETCH_ITEMS = 6
        private const val MIN_MODEL_BYTES = 80L * 1024 * 1024
        private const val WAV_HEADER_BYTES = 44L
        private const val AUDIO_CACHE_BYTES = 32L * 1024 * 1024
        private const val MAX_CACHE_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val MAX_TEMP_AGE_MS = 24L * 60 * 60 * 1000
    }
}
