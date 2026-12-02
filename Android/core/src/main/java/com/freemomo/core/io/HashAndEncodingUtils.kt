package com.freemomo.core.io

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/**
 * Provides deterministic SHA-256 digests and automatic BOM / UTF-8 / GB18030 / UTF-16
 * character encoding detection for offline wordbook imports and backup verification.
 */
object HashAndEncodingUtils {

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    data class DecodedText(
        val content: String,
        val detectedCharset: String
    )

    fun decodeWithAutoCharset(rawBytes: ByteArray): DecodedText {
        if (rawBytes.isEmpty()) return DecodedText("", "UTF-8")

        // 1. Check explicit BOMs
        if (rawBytes.size >= 3 &&
            rawBytes[0] == 0xEF.toByte() &&
            rawBytes[1] == 0xBB.toByte() &&
            rawBytes[2] == 0xBF.toByte()
        ) {
            val text = String(rawBytes, 3, rawBytes.size - 3, Charsets.UTF_8)
            return DecodedText(text, "UTF-8-BOM")
        }
        if (rawBytes.size >= 2 &&
            rawBytes[0] == 0xFF.toByte() &&
            rawBytes[1] == 0xFE.toByte()
        ) {
            val text = String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16LE)
            return DecodedText(text, "UTF-16LE")
        }
        if (rawBytes.size >= 2 &&
            rawBytes[0] == 0xFE.toByte() &&
            rawBytes[1] == 0xFF.toByte()
        ) {
            val text = String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16BE)
            return DecodedText(text, "UTF-16BE")
        }

        // 2. Strict UTF-8 validation
        try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val decoded = decoder.decode(ByteBuffer.wrap(rawBytes)).toString()
            return DecodedText(decoded, "UTF-8")
        } catch (_: CharacterCodingException) {
            // Fall through to Chinese GB18030 / GBK encoding common in user-exported CSV/TXT wordlists
        }

        val gbCharset = runCatching { Charset.forName("GB18030") }
            .getOrElse { Charset.forName("GBK") }
        return DecodedText(String(rawBytes, gbCharset), gbCharset.name())
    }

    fun readAllBytesBounded(input: InputStream, maxBytes: Long = 64L * 1024L * 1024L): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= maxBytes) { "文件大小超出安全导入上限 (${maxBytes / (1024 * 1024)} MB)" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
