package com.freemomo.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PronunciationUtterance(val text: String, val repeats: Int = 1)

@Singleton
class PronunciationPlayer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val speechEngine: OfflineSpeechEngine,
    private val googleSpeech: GoogleOnlineSpeech
) {
    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playback: Job? = null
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

    fun prewarm(texts: List<String>, voice: PronunciationVoice) = onMain {
        prefetch?.cancel()
        if (voice.googleOnline) return@onMain
        prefetch = scope.launch {
            try {
                speechEngine.prewarm(texts, voice)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.d(TAG, "Speech pre-generation stopped", error)
            }
        }
    }

    fun speak(
        text: String,
        voice: PronunciationVoice,
        rate: Float = 1f,
        repeats: Int = 1
    ) = speakSequence(listOf(PronunciationUtterance(text, repeats)), voice, rate)

    fun speakSequence(
        utterances: List<PronunciationUtterance>,
        voice: PronunciationVoice,
        rate: Float
    ) {
        val queue = utterances.filter { it.text.isNotBlank() && it.repeats > 0 }
        if (queue.isEmpty()) return
        onMain {
            playback?.cancel()
            clearError()
            playback = scope.launch {
                for (utterance in queue) {
                    try {
                        val speed = rate.coerceIn(0.5f, 2f)
                        val repeats = utterance.repeats.coerceIn(1, 3)
                        if (voice.googleOnline) {
                            playGoogle(utterance.text, voice.accent, speed, repeats)
                        } else {
                            val file = try {
                                _generating.value = true
                                checkNotNull(speechEngine.synthesize(utterance.text, voice))
                            } finally {
                                _generating.value = false
                            }
                            playFile(file, speed, repeats)
                        }
                        val engine = if (voice.googleOnline) "Google ${voice.accent}" else voice.id
                        Log.d(TAG, "Completed $engine playback (${utterance.text.length} chars, ${rate}x)")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.e(TAG, "Pronunciation failed (${error.javaClass.simpleName})")
                        _error.value = if (voice.googleOnline) "Google 在线发音不可用，请检查网络或切换到本地离线。"
                            else "离线语音未能播放，请重试。"
                        break
                    } catch (error: LinkageError) {
                        Log.e(TAG, "Sherpa-ONNX audio runtime could not load", error)
                        _error.value = "当前设备无法加载离线语音模型。"
                        break
                    }
                }
            }
        }
    }

    fun stop() = onMain {
        playback?.cancel()
        prefetch?.cancel()
    }

    private suspend fun playGoogle(text: String, accent: PronunciationAccent, rate: Float, repeats: Int) {
        repeat(repeats) {
            for (chunk in googleSpeechChunks(text)) {
                val clip = File.createTempFile("google-speech-", ".mp3", context.cacheDir)
                try {
                    _generating.value = true
                    val bytes = googleSpeech.fetch(chunk, accent)
                    withContext(Dispatchers.IO) { clip.writeBytes(bytes) }
                    _generating.value = false
                    playFile(clip, rate, 1)
                } finally {
                    _generating.value = false
                    clip.delete()
                }
            }
        }
    }

    private suspend fun playFile(file: File, rate: Float, repeats: Int) {
        val media = MediaPlayer()
        try {
            suspendCancellableCoroutine { completion ->
                var remaining = repeats
                media.setAudioAttributes(attributes)
                media.setDataSource(file.absolutePath)
                media.setOnPreparedListener {
                    if (completion.isActive) {
                        runCatching {
                            media.playbackParams = PlaybackParams().allowDefaults().setSpeed(rate)
                            media.start()
                            _playing.value = true
                        }.onFailure(completion::resumeWithException)
                    }
                }
                media.setOnCompletionListener {
                    if (completion.isActive) {
                        if (--remaining == 0) completion.resume(Unit)
                        else runCatching { media.start() }.onFailure(completion::resumeWithException)
                    }
                }
                media.setOnErrorListener { _, what, extra ->
                    if (completion.isActive) {
                        completion.resumeWithException(IllegalStateException("MediaPlayer error $what/$extra"))
                    }
                    true
                }
                media.prepareAsync()
            }
        } finally {
            _playing.value = false
            media.release()
        }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    private companion object {
        const val TAG = "FreeMomoAudio"
    }
}
