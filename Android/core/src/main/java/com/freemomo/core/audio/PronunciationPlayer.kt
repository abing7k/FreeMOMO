package com.freemomo.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class PronunciationAccent(val locale: Locale) {
    UK(Locale.UK),
    US(Locale.US)
}

@Singleton
class PronunciationPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val phonon: PhononSpeechEngine
) {
    private data class Request(
        val text: String,
        val rate: Float,
        val repeats: Int
    )

    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var player: MediaPlayer? = null
    private var generation = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var synthesis: Job? = null
    private var prefetch: Job? = null

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _playing = MutableStateFlow(false)
    val playing = _playing.asStateFlow()
    private val _generating = MutableStateFlow(false)
    val generating = _generating.asStateFlow()

    fun clearError() {
        _error.value = null
    }

    fun prewarm(texts: List<String>, accent: PronunciationAccent) {
        onMain {
            prefetch?.cancel()
            val nextAudio = texts.asSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .distinct()
                .take(MAX_PREFETCH_ITEMS)
                .toList()
            if (nextAudio.isEmpty()) return@onMain

            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    phonon.prewarm(nextAudio, accent)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Log.d(TAG, "Speech pre-generation stopped", error)
                } finally {
                    if (prefetch === currentCoroutineContext()[Job]) prefetch = null
                }
            }
            prefetch = job
            job.start()
        }
    }

    fun speak(
        text: String,
        accent: PronunciationAccent = PronunciationAccent.US,
        rate: Float = 1f,
        repeats: Int = 1
    ) {
        if (text.isBlank() || repeats <= 0) return
        onMain {
            stopCurrent()
            clearError()
            val request = Request(text.trim(), rate.coerceIn(0.5f, 2f), repeats.coerceIn(1, 3))
            synthesizeAndPlay(request, accent, generation)
        }
    }

    fun stop() = onMain { stopCurrent() }

    private fun synthesizeAndPlay(request: Request, accent: PronunciationAccent, requestGeneration: Int) {
        _generating.value = true
        synthesis = scope.launch {
            val file = try {
                phonon.synthesize(request.text, accent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e(TAG, "Phonon synthesis failed", error)
                null
            } catch (error: LinkageError) {
                Log.e(TAG, "LiteRT audio runtime could not load", error)
                null
            }
            if (requestGeneration != generation) return@launch
            synthesis = null
            _generating.value = false
            if (file == null) {
                _error.value = "Phonon 离线语音合成失败，请重试或检查设备兼容性。"
            } else {
                playFile(request, file, requestGeneration)
            }
        }
    }

    private fun playFile(request: Request, file: File, requestGeneration: Int) {
        val media = MediaPlayer()
        player = media
        try {
            media.setAudioAttributes(attributes)
            media.setDataSource(file.absolutePath)
            var played = 1
            media.setOnPreparedListener {
                if (player === media && requestGeneration == generation) {
                    runCatching {
                        media.playbackParams = media.playbackParams.setSpeed(request.rate)
                        media.start()
                        _playing.value = true
                    }.onFailure { error ->
                        Log.e(TAG, "Could not start synthesized audio", error)
                        release(media)
                        _error.value = "合成语音无法播放，请检查媒体音量。"
                    }
                }
            }
            media.setOnCompletionListener {
                if (player === media) {
                    if (played++ < request.repeats) {
                        media.start()
                    } else {
                        release(media)
                    }
                }
            }
            media.setOnErrorListener { _, _, _ ->
                if (player === media) {
                    release(media)
                    _error.value = "合成语音无法播放，请重试。"
                }
                true
            }
            media.prepareAsync()
        } catch (error: Exception) {
            Log.e(TAG, "Could not prepare synthesized audio", error)
            release(media)
            _error.value = "合成语音无法播放，请重试。"
        }
    }

    private fun release(media: MediaPlayer) {
        if (player === media) player = null
        _playing.value = false
        runCatching { media.release() }
    }

    private fun stopCurrent() {
        generation++
        synthesis?.cancel()
        synthesis = null
        prefetch?.cancel()
        prefetch = null
        _generating.value = false
        player?.let(::release)
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    companion object {
        private const val TAG = "FreeMomoAudio"
        private const val MAX_PREFETCH_ITEMS = 6
    }
}
