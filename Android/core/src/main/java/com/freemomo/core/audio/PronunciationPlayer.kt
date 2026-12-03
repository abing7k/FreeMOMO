package com.freemomo.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dagger.hilt.android.qualifiers.ApplicationContext
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val kokoro: KokoroSpeechEngine
) {
    private data class Request(
        val text: String,
        val accent: PronunciationAccent,
        val rate: Float,
        val repeats: Int,
        val audio: String?
    )

    private val main = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private var engine: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private var pending: Request? = null
    private var generation = 0
    private var ready = false
    private var requestNumber = 0
    private var awaitingSpeech = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var synthesis: Job? = null

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _playing = MutableStateFlow(false)
    val playing = _playing.asStateFlow()
    private val _generating = MutableStateFlow(false)
    val generating = _generating.asStateFlow()

    fun clearError() { _error.value = null }

    fun speak(
        text: String,
        accent: PronunciationAccent = PronunciationAccent.US,
        localAudioUri: String? = null,
        rate: Float = 1f,
        repeats: Int = 1
    ) {
        if (text.isBlank() || repeats <= 0) return
        onMain {
            stopCurrent()
            clearError()
            val request = Request(text.trim(), accent, rate.coerceIn(0.5f, 2f), repeats.coerceIn(1, 3), localAudioUri)
            val played = !request.audio.isNullOrBlank() && playFile(request)
            if (!played) playKokoro(request)
        }
    }

    fun stop() = onMain { stopCurrent() }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post { block() }
    }

    private fun stopCurrent() {
        synthesis?.cancel()
        synthesis = null
        _generating.value = false
        pending = null
        requestNumber++
        awaitingSpeech = false
        _playing.value = false
        engine?.stop()
        player?.release()
        player = null
    }

    private fun playTts(request: Request, allowRetry: Boolean) {
        if (!ready) {
            pending = request
            if (engine == null) startEngine()
            return
        }
        val tts = engine ?: return
        val locale = request.accent.locale
        val voice = runCatching {
            tts.voices.orEmpty().filter {
                !it.isNetworkConnectionRequired && it.locale.language == locale.language &&
                    !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }.maxWithOrNull(compareBy({ it.locale.country == locale.country }, { it.quality }))
        }.getOrNull()
        if (voice == null || tts.setVoice(voice) != TextToSpeech.SUCCESS) {
            if (allowRetry) {
                restartEngine(request)
            } else {
                _error.value = "当前语音引擎没有可用的离线英语语音。请在系统文字转语音设置中下载英语语音。"
            }
            return
        }
        tts.setSpeechRate(request.rate)
        val requestId = ++requestNumber
        awaitingSpeech = true
        repeat(request.repeats) { index ->
            val utteranceId = "$requestId:${index == request.repeats - 1}"
            if (tts.speak(
                    request.text,
                    if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                    null,
                    utteranceId
                ) == TextToSpeech.ERROR
            ) {
                awaitingSpeech = false
                if (allowRetry) restartEngine(request)
                else _error.value = "无法播放语音，请检查系统语音引擎和媒体音量。"
                return
            }
        }
        main.postDelayed({
            if (requestId == requestNumber && awaitingSpeech) {
                awaitingSpeech = false
                engine?.stop()
                _error.value = "语音引擎没有开始播放，请在系统语音设置中检查离线英语语音。"
            }
        }, 8_000)
    }

    private fun restartEngine(request: Request) {
        ready = false
        engine?.shutdown()
        engine = null
        pending = request
        startEngine()
    }

    private fun startEngine() {
        val attempt = ++generation
        engine = TextToSpeech(context) { status ->
            main.post {
                if (generation != attempt) return@post
                val tts = engine ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    engineFailed()
                    return@post
                }
                ready = true
                tts.setAudioAttributes(attributes)
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        main.post {
                            if (isCurrentUtterance(utteranceId)) {
                                awaitingSpeech = false
                                _playing.value = true
                            }
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        main.post {
                            if (isCurrentUtterance(utteranceId) && utteranceId.orEmpty().endsWith(":true")) {
                                awaitingSpeech = false
                                _playing.value = false
                            }
                        }
                    }
                    @Deprecated("Deprecated by Android")
                    override fun onError(utteranceId: String?) {
                        main.post {
                            if (isCurrentUtterance(utteranceId)) {
                                awaitingSpeech = false
                                _playing.value = false
                                _error.value = "语音播放失败。可在发音设置中试听并检查系统离线语音。"
                            }
                        }
                    }
                })
                val request = pending
                pending = null
                if (request != null) playTts(request, allowRetry = false)
            }
        }
        main.postDelayed({ if (generation == attempt && !ready) engineFailed() }, 8_000)
    }

    private fun isCurrentUtterance(id: String?): Boolean = id?.substringBefore(':')?.toIntOrNull() == requestNumber

    private fun engineFailed() {
        generation++
        engine?.shutdown()
        engine = null
        if (pending != null) _error.value = "无法启动系统语音引擎，请在系统文字转语音设置中启用引擎。"
        pending = null
    }

    private fun playKokoro(request: Request) {
        val current = requestNumber
        _generating.value = true
        synthesis = scope.launch {
            val file = try {
                kokoro.synthesize(request.text, request.accent)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("FreeMomoAudio", "Kokoro synthesis failed", error)
                null
            } catch (error: LinkageError) {
                Log.w("FreeMomoAudio", "Kokoro runtime could not load", error)
                null
            }
            if (current != requestNumber) return@launch
            _generating.value = false
            val prepared = file != null && prepareMedia(request, { playTts(request, allowRetry = true) }) { media ->
                media.setDataSource(file.absolutePath)
            }
            if (!prepared) playTts(request, allowRetry = true)
        }
    }

    private fun playFile(request: Request): Boolean {
        val source = requireNotNull(request.audio)
        val uri = Uri.parse(source)
        val file = when (uri.scheme) {
            null -> File(source)
            "file" -> uri.path?.let(::File)
            "content" -> null
            else -> return false
        }
        if (uri.scheme != "content") {
            val allowed = runCatching {
                val base = context.filesDir.canonicalFile.path + File.separator
                file?.isFile == true && file.canonicalPath.startsWith(base)
            }.getOrDefault(false)
            if (!allowed) return false
        }
        return prepareMedia(request, { playKokoro(request) }) { media ->
            if (file != null) media.setDataSource(file.canonicalPath) else media.setDataSource(context, uri)
        }
    }

    private fun prepareMedia(
        request: Request,
        onFailure: () -> Unit,
        setSource: (MediaPlayer) -> Unit
    ): Boolean {
        val media = MediaPlayer()
        return runCatching {
            player = media
            media.setAudioAttributes(attributes)
            setSource(media)
            var played = 1
            media.setOnPreparedListener {
                if (player === media) {
                    runCatching {
                        media.playbackParams = media.playbackParams.setSpeed(request.rate)
                        media.start()
                        _playing.value = true
                    }.onFailure {
                        player = null
                        media.release()
                        onFailure()
                    }
                }
            }
            media.setOnCompletionListener {
                if (player === media) {
                    if (played++ < request.repeats) media.start()
                    else {
                        player = null
                        _playing.value = false
                        media.release()
                    }
                }
            }
            media.setOnErrorListener { _, _, _ ->
                if (player === media) {
                    player = null
                    _playing.value = false
                    media.release()
                    onFailure()
                }
                true
            }
            media.prepareAsync()
            true
        }.getOrElse {
            player = null
            media.release()
            false
        }
    }
}
