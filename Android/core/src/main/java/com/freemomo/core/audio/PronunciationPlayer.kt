package com.freemomo.core.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.speech.tts.TextToSpeech
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class PronunciationAccent {
    UK,
    US
}

/**
 * Offline-first pronunciation player supporting bundled/imported local audio files and
 * Android native [TextToSpeech] (UK & US accents) with zero network requirement.
 */
@Singleton
class PronunciationPlayer @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private var tts: TextToSpeech? = null
    private val _ttsReady = MutableStateFlow(false)
    val ttsReady: StateFlow<Boolean> = _ttsReady.asStateFlow()

    init {
        initTtsSafely()
    }

    private fun initTtsSafely() {
        runCatching {
            tts = TextToSpeech(context) { status ->
                _ttsReady.value = (status == TextToSpeech.SUCCESS)
            }
        }
    }

    fun speak(
        text: String,
        accent: PronunciationAccent = PronunciationAccent.US,
        localAudioUri: String? = null
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        // 1. Prefer authorized local offline audio file if present
        if (!localAudioUri.isNullOrBlank()) {
            val playedLocal = playLocalFile(localAudioUri)
            if (playedLocal) return
        }

        // 2. Fallback to Android system offline TTS
        val engine = tts ?: return
        if (!_ttsReady.value) return
        runCatching {
            val targetLocale = when (accent) {
                PronunciationAccent.UK -> Locale.UK
                PronunciationAccent.US -> Locale.US
            }
            val availability = engine.isLanguageAvailable(targetLocale)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                engine.language = targetLocale
            } else {
                engine.language = Locale.ENGLISH
            }
            engine.setSpeechRate(0.95f)
            engine.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, "freemomo_${cleanText.hashCode()}")
        }
    }

    private fun playLocalFile(uriOrPath: String): Boolean {
        return runCatching {
            val player = MediaPlayer()
            if (uriOrPath.startsWith("content://") || uriOrPath.startsWith("file://")) {
                player.setDataSource(context, Uri.parse(uriOrPath))
            } else {
                val file = File(uriOrPath)
                if (!file.exists()) {
                    player.release()
                    return false
                }
                player.setDataSource(file.absolutePath)
            }
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                true
            }
            player.prepare()
            player.start()
            true
        }.getOrDefault(false)
    }

    fun shutdown() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
    }
}
