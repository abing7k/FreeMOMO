package com.freemomo.sync.webdav

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Lightweight RFC-4918 WebDAV protocol client supporting PROPFIND, MKCOL, GET, PUT, and atomic MOVE
 * for crash-safe & resumable incremental event synchronization.
 */
class WebDavClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?><D:propfind xmlns:D="DAV:"><D:allprop/></D:propfind>"""
    }

    private fun buildUrl(serverUrl: String, remotePath: String): String {
        val base = serverUrl.trimEnd('/')
        val rel = if (remotePath.startsWith("/")) remotePath else "/$remotePath"
        return base + rel
    }

    private fun Request.Builder.withBasicAuth(username: String, password: String): Request.Builder {
        if (username.isNotBlank() || password.isNotBlank()) {
            header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
        }
        return this
    }

    suspend fun testConnection(
        serverUrl: String,
        username: String,
        password: String,
        remoteDir: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(serverUrl.startsWith("http://") || serverUrl.startsWith("https://")) {
                "WebDAV URL 必须以 https:// 或 http:// 开头"
            }
            val url = buildUrl(serverUrl, "/")
            val request = Request.Builder()
                .url(url)
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
                .header("Depth", "0")
                .withBasicAuth(username, password)
                .build()

            httpClient.newCall(request).execute().use { resp ->
                when (resp.code) {
                    200, 207 -> {
                        ensureDirectoryHierarchy(serverUrl, username, password, remoteDir)
                        "连接成功 (HTTP ${resp.code})"
                    }
                    401, 403 -> throw SecurityException("WebDAV 身份认证失败 (HTTP ${resp.code})，请检查用户名或应用专用密码")
                    else -> throw IOException("WebDAV 服务响应异常 (HTTP ${resp.code})")
                }
            }
        }
    }

    suspend fun ensureDirectoryHierarchy(
        serverUrl: String,
        username: String,
        password: String,
        remoteDir: String
    ) = withContext(Dispatchers.IO) {
        val segments = remoteDir.trim('/').split('/').filter { it.isNotBlank() }
        var current = ""
        for (seg in segments) {
            current += "/$seg"
            val url = buildUrl(serverUrl, "$current/")
            val mkcolReq = Request.Builder()
                .url(url)
                .method("MKCOL", ByteArray(0).toRequestBody(null))
                .withBasicAuth(username, password)
                .build()
            httpClient.newCall(mkcolReq).execute().use { resp ->
                // 201 Created, 405 Method Not Allowed (already exists), or 200/207 are all valid
                if (resp.code == 401 || resp.code == 403) {
                    throw SecurityException("WebDAV 目录创建认证失败 (HTTP ${resp.code})")
                }
            }
        }
    }

    suspend fun listRemoteFiles(
        serverUrl: String,
        username: String,
        password: String,
        remoteDir: String
    ): List<String> = withContext(Dispatchers.IO) {
        val cleanDir = "/" + remoteDir.trim('/') + "/"
        val url = buildUrl(serverUrl, cleanDir)
        val req = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .withBasicAuth(username, password)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@withContext emptyList()
            if (resp.code == 401 || resp.code == 403) {
                throw SecurityException("WebDAV 认证失败 (HTTP ${resp.code})")
            }
            if (resp.code !in listOf(200, 207)) {
                throw IOException("PROPFIND 失败 (HTTP ${resp.code})")
            }
            val xml = resp.body?.string().orEmpty()
            // Extract <d:href> / <D:href> / <href> entries cleanly
            val hrefRegex = Regex("""<(?:[A-Za-z0-9_]+:)?href>\s*([^<\s]+)\s*</(?:[A-Za-z0-9_]+:)?href>""", RegexOption.IGNORE_CASE)
            hrefRegex.findAll(xml)
                .map { it.groupValues[1].trimEnd('/') }
                .map { it.substringAfterLast('/') }
                .filter { it.endsWith(".json", ignoreCase = true) && !it.endsWith(".tmp") }
                .distinct()
                .sorted()
                .toList()
        }
    }

    suspend fun downloadJsonFile(
        serverUrl: String,
        username: String,
        password: String,
        remoteFilePath: String
    ): String = withContext(Dispatchers.IO) {
        val url = buildUrl(serverUrl, remoteFilePath)
        val req = Request.Builder()
            .url(url)
            .get()
            .withBasicAuth(username, password)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("GET $remoteFilePath 失败 (HTTP ${resp.code})")
            }
            resp.body?.string() ?: throw IOException("空响应体: $remoteFilePath")
        }
    }

    /**
     * Crash-safe atomic upload: writes to `<path>.tmp` first, then commits via WebDAV `MOVE`
     * (falling back to direct `PUT` if a lightweight server omits `MOVE`).
     */
    suspend fun uploadJsonAtomically(
        serverUrl: String,
        username: String,
        password: String,
        remoteFilePath: String,
        jsonPayload: String
    ) = withContext(Dispatchers.IO) {
        val tmpUrl = buildUrl(serverUrl, "$remoteFilePath.tmp")
        val finalUrl = buildUrl(serverUrl, remoteFilePath)
        val bodyBytes = jsonPayload.toByteArray(Charsets.UTF_8)

        val putTmp = Request.Builder()
            .url(tmpUrl)
            .put(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
            .withBasicAuth(username, password)
            .build()

        httpClient.newCall(putTmp).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("WebDAV PUT 临时文件失败 (HTTP ${resp.code})")
            }
        }

        val moveReq = Request.Builder()
            .url(tmpUrl)
            .method("MOVE", ByteArray(0).toRequestBody(null))
            .header("Destination", finalUrl)
            .header("Overwrite", "T")
            .withBasicAuth(username, password)
            .build()

        httpClient.newCall(moveReq).execute().use { moveResp ->
            if (moveResp.code !in listOf(200, 201, 204)) {
                // Fallback direct PUT for servers that only implement basic PUT/GET/PROPFIND
                val putDirect = Request.Builder()
                    .url(finalUrl)
                    .put(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
                    .withBasicAuth(username, password)
                    .build()
                httpClient.newCall(putDirect).execute().use { directResp ->
                    if (!directResp.isSuccessful) {
                        throw IOException("WebDAV 提交最终文件失败 (HTTP ${directResp.code})")
                    }
                }
            }
        }
    }
}
