package com.freemomo.core.audio

import android.content.Context
import android.util.Log
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.CoroutineContext

enum class PronunciationAccent { US, UK }

data class PronunciationVoice(
    val accent: PronunciationAccent,
    val male: Boolean = false,
    val googleOnline: Boolean = false
) {
    internal val phonemizerVoice: String
        get() = if (accent == PronunciationAccent.US) "en-us" else "en-GB-x-rp"

    // Kokoro v1.1-zh has no native English male embedding. Use its zm_010
    // timbre with the selected English phonemizer rules for the trial.
    internal val speakerId: Int
        get() = when {
            male -> 59  // zm_010
            accent == PronunciationAccent.US -> 0  // af_maple
            else -> 2  // bf_vale
        }

    internal val id: String
        get() = "${if (accent == PronunciationAccent.US) "en-us" else "en-gb"}-$speakerId"
}

@Singleton
class OfflineSpeechEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Mutex()
    private var tts: OfflineTts? = null

    suspend fun synthesize(text: String, voice: PronunciationVoice): File? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (text.isBlank() || text.length > MAX_INPUT_LENGTH) return@withLock null
            currentCoroutineContext().ensureActive()

            val directory = File(context.cacheDir, AUDIO_CACHE_DIR)
            check(directory.isDirectory || directory.mkdirs())
            val cacheKey = MessageDigest.getInstance("SHA-256")
                .digest("$MODEL_DIR|${voice.id}|${text.trim()}".toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val cached = File(directory, "$cacheKey.wav")
            if (cached.length() > WAV_HEADER_BYTES) {
                cached.setLastModified(System.currentTimeMillis())
                return@withLock cached
            }

            val coroutine = currentCoroutineContext()
            val engine = engine()
            coroutine.ensureActive()
            val phonemes = checkNotNull(piperPhonemizeText(text.trim(), voice.phonemizerVoice)) {
                "Could not phonemize English text"
            }
            val sentences = try {
                Array(phonemes.numSentences) { index ->
                    phonemes.getPhonemes(index).toKokoroPhonemes()
                }
            } finally {
                phonemes.close()
            }
            if (sentences.isEmpty()) return@withLock null
            val result = engine.generateWithConfigAndCallback(
                text = "",
                config = GenerationConfig(sid = voice.speakerId, phonemeCodepoints = sentences),
                callback = SynthesisCallback(coroutine)
            )
            coroutine.ensureActive()
            if (result.samples.isEmpty() || result.sampleRate <= 0) return@withLock null

            val temporary = File.createTempFile("speech-", ".tmp", directory)
            try {
                check(result.save(temporary.absolutePath)) { "Could not write synthesized audio" }
                check(temporary.renameTo(cached)) { "Could not commit synthesized audio" }
                pruneCache(directory, cached)
                Log.d(TAG, "Generated ${voice.id} audio (${result.sampleRate} Hz, ${text.length} chars)")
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

    // Sherpa 2.0.2 looks up the typed invoke(float[]) method via JNI.
    private class SynthesisCallback(private val coroutine: CoroutineContext) : (FloatArray) -> Int {
        override fun invoke(samples: FloatArray): Int = if (coroutine.isActive) 1 else 0
    }

    private fun IntArray.toKokoroPhonemes(): IntArray = buildList {
        for (phoneme in this@toKokoroPhonemes) {
            when (phoneme) {
                'ɚ'.code -> {
                    add('ə'.code)
                    add('ɹ'.code)
                }
                'ɝ'.code -> {
                    add('ɜ'.code)
                    add('ɹ'.code)
                }
                else -> add(phoneme)
            }
        }
    }.toIntArray()

    private fun engine(): OfflineTts {
        tts?.let { return it }

        check(piperPhonemizeInitialize(context) >= 0) { "Could not initialize the English phonemizer" }
        val engine = OfflineTts(
            assetManager = context.assets,
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = "$MODEL_DIR/model.int8.onnx",
                        voices = "$MODEL_DIR/voices.bin",
                        tokens = "$MODEL_DIR/tokens.txt"
                    ),
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                )
            )
        )
        tts = engine
        removeLegacySpeechAssets()
        return engine
    }

    private fun removeLegacySpeechAssets() {
        listOf("phonon_int8.litertlm", "kokoro_int8_fp16.litertlm").forEach { name ->
            File(context.filesDir, name).delete()
            File(context.filesDir, "$name.part").delete()
        }
        listOf("phonon-audio", "phonon-runtime", "speech-runtime", "kokoro-v1-int8").forEach { name ->
            File(context.cacheDir, name).deleteRecursively()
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
        const val DISPLAY_NAME = "Kokoro-82M v1.1 · Sherpa-ONNX"
        private const val MODEL_DIR = "kokoro-int8-multi-lang-v1_1"
        private const val TAG = "FreeMomoSpeech"
        private const val AUDIO_CACHE_DIR = "kokoro-v1.1-audio"
        private const val MAX_INPUT_LENGTH = 1_000
        private const val MAX_PREFETCH_ITEMS = 6
        private const val WAV_HEADER_BYTES = 44L
        private const val AUDIO_CACHE_BYTES = 32L * 1024 * 1024
        private const val MAX_CACHE_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val MAX_TEMP_AGE_MS = 24L * 60 * 60 * 1000
    }
}
