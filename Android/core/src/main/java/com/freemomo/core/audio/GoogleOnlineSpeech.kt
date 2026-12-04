package com.freemomo.core.audio

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class GoogleOnlineSpeech @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    suspend fun fetch(text: String, accent: PronunciationAccent): ByteArray =
        suspendCancellableCoroutine { result ->
            val url = "https://translate.google.com/translate_tts".toHttpUrl().newBuilder()
                .addQueryParameter("ie", "UTF-8")
                .addQueryParameter("client", "tw-ob")
                .addQueryParameter("tl", if (accent == PronunciationAccent.UK) "en-GB" else "en-US")
                .addQueryParameter("q", text)
                .build()
            val call = client.newCall(Request.Builder().url(url).build())
            result.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    result.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    val audio = runCatching {
                        response.use {
                            val body = it.body
                            if (!it.isSuccessful || body?.contentType()?.type != "audio") {
                                throw IOException("Google returned HTTP ${it.code} without audio")
                            }
                            val source = body.source()
                            if (source.request(MAX_AUDIO_BYTES + 1)) throw IOException("Audio exceeds the download limit")
                            source.readByteArray().also { bytes ->
                                if (bytes.isEmpty()) throw IOException("Google returned empty audio")
                            }
                        }
                    }
                    audio.fold(result::resume, result::resumeWithException)
                }
            })
        }

    private companion object {
        const val MAX_AUDIO_BYTES = 1024L * 1024
    }
}

internal fun googleSpeechChunks(raw: String): Sequence<String> = sequence {
    var text = raw.trim()
    while (text.length > 180) {
        val limit = if (text[179].isHighSurrogate()) 179 else 180
        val boundary = text.take(limit).indexOfLast { it.isWhitespace() || it in ".!?,;" } + 1
        val end = if (boundary > limit / 2) boundary else limit
        yield(text.take(end).trim())
        text = text.drop(end).trimStart()
    }
    if (text.isNotEmpty()) yield(text)
}
