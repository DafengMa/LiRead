package com.liread.app.web

import android.content.Context
import android.webkit.CookieManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

/**
 * 网页里的书籍文件下载：带上 WebView 的 Cookie 去请求，落盘后交给书库导入。
 */
object BookDownloader {

    private val BOOK_EXTENSIONS = listOf("epub", "pdf", "txt", "md", "html", "htm", "mobi", "azw3", "text", "log")

    fun isBookFile(url: String): Boolean {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return BOOK_EXTENSIONS.any { path.endsWith(".$it") }
    }

    suspend fun download(
        context: Context,
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val fileName = resolveFileName(url, contentDisposition, mimeType)
        val target = File(dir, "${System.currentTimeMillis()}_$fileName")

        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 45000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", userAgent ?: "Mozilla/5.0 (Linux; Android 13) LiRead/1.1")
            CookieManager.getInstance().getCookie(url)?.let { setRequestProperty("Cookie", it) }
        }

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("服务器返回 HTTP $code")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) onProgress((downloaded.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        if (!target.exists() || target.length() < 200L) {
            target.delete()
            throw IllegalStateException("下载到的内容为空")
        }
        onProgress(1f)
        target
    }

    private fun resolveFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val fromDisposition = contentDisposition?.let { header ->
            val utf8 = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE)
                .find(header)?.groupValues?.get(1)
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            val plain = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
                .find(header)?.groupValues?.get(1)
            utf8 ?: plain
        }

        val fromUrl = url.substringBefore('?').substringAfterLast('/')
            .let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .takeIf { it.contains('.') && it.length in 3..120 }

        var name = fromDisposition?.takeIf { it.isNotBlank() } ?: fromUrl ?: "book_${System.currentTimeMillis()}"
        name = name.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").ifBlank { "book" }

        if (!name.contains('.')) {
            name += extensionForMime(mimeType)
        }
        return name
    }

    private fun extensionForMime(mime: String?): String = when (mime?.lowercase(Locale.ROOT)) {
        "application/epub+zip" -> ".epub"
        "application/pdf" -> ".pdf"
        "text/html" -> ".html"
        "text/markdown" -> ".md"
        else -> ".txt"
    }
}