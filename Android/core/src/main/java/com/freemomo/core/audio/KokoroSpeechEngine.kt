package com.freemomo.core.audio

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KokoroSpeechEngine @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Mutex()
    private var accentInUse: PronunciationAccent? = null
    private var tts: OfflineTts? = null
    private val lexiconKeys = mutableMapOf<PronunciationAccent, LongArray>()

    suspend fun synthesize(text: String, accent: PronunciationAccent): File? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (text.length > MAX_INPUT_LENGTH) return@withLock null
            val normalized = normalize(text)
            if (!isCovered(normalized, accent)) return@withLock null

            val directory = File(context.cacheDir, MODEL_DIR)
            check(directory.isDirectory || directory.mkdirs())
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${accent.name}:$text".toByteArray())
                .joinToString("") { "%02x".format(it) }
            val cached = File(directory, "$digest.wav")
            if (cached.length() > 44) {
                cached.setLastModified(System.currentTimeMillis())
                return@withLock cached
            }

            ensureActive()
            val speaker = when (accent) {
                PronunciationAccent.US -> 3 // af_heart
                PronunciationAccent.UK -> 21 // bf_emma
            }
            val audio = engine(accent).generate(normalized, sid = speaker)
            ensureActive()
            if (audio.samples.isEmpty() || audio.sampleRate <= 0) return@withLock null

            val temporary = File.createTempFile("kokoro-", ".tmp", directory)
            try {
                check(audio.save(temporary.absolutePath)) { "Could not write synthesized audio" }
                check(temporary.renameTo(cached)) { "Could not commit synthesized audio" }
                pruneCache(directory, cached)
                Log.d(TAG, "Generated Kokoro ${accent.name} audio (${audio.sampleRate} Hz)")
                cached
            } finally {
                temporary.delete()
            }
        }
    }

    private fun engine(accent: PronunciationAccent): OfflineTts {
        tts?.takeIf { accentInUse == accent }?.let { return it }
        tts?.release()
        tts = null
        accentInUse = null
        val lexicon = lexiconName(accent)
        return OfflineTts(
            assetManager = context.assets,
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = "$MODEL_DIR/model.int8.onnx",
                        voices = "$MODEL_DIR/voices.bin",
                        tokens = "$MODEL_DIR/tokens.txt",
                        lexicon = "$MODEL_DIR/$lexicon.txt"
                    ),
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                )
            )
        ).also {
            tts = it
            accentInUse = accent
        }
    }

    private fun lexiconName(accent: PronunciationAccent) =
        if (accent == PronunciationAccent.US) "lexicon-us-en" else "lexicon-gb-en"

    private fun normalize(text: String): String =
        text.replace('’', '\'').replace('–', '-').replace('—', ',')
            .replace('“', ' ').replace('”', ' ').replace('"', ' ')
            .replace('(', ' ').replace(')', ' ')

    private fun isCovered(text: String, accent: PronunciationAccent): Boolean {
        val words = WORD_BREAK.split(text).filter(String::isNotBlank)
        if (words.isEmpty()) return false
        val keys = lexiconKeys.getOrPut(accent) {
            val bytes = context.assets.open("$MODEL_DIR/${lexiconName(accent)}.idx").use { it.readBytes() }
            LongArray(bytes.size / Long.SIZE_BYTES).also {
                ByteBuffer.wrap(bytes).asLongBuffer().get(it)
            }
        }
        val sha = MessageDigest.getInstance("SHA-256")
        fun contains(word: String): Boolean {
            val hash = ByteBuffer.wrap(sha.digest(word.lowercase(Locale.ROOT).toByteArray())).long
            return keys.binarySearch(hash) >= 0
        }
        return words.all { word -> contains(word) || ('-' in word && word.split('-').filter(String::isNotEmpty)
            .let { parts -> parts.isNotEmpty() && parts.all(::contains) }) }
    }

    private fun pruneCache(directory: File, keep: File) {
        var remaining = CACHE_BYTES - keep.length()
        directory.listFiles { file -> file.extension == "wav" && file != keep }
            ?.sortedByDescending(File::lastModified)?.forEach { file ->
                if (file.length() <= remaining) remaining -= file.length() else file.delete()
            }
    }

    companion object {
        const val DISPLAY_NAME = "Kokoro-82M v1.0 · INT8"
        private const val MODEL_DIR = "kokoro-v1-int8"
        private const val TAG = "FreeMomoKokoro"
        private val WORD_BREAK = Regex("""[\s,.!?;:]+""")
        private const val MAX_INPUT_LENGTH = 500
        private const val CACHE_BYTES = 32L * 1024 * 1024
    }
}
