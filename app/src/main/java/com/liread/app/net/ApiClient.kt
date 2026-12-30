package com.liread.app.net

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL

data class Post(
    val id: String,
    val author: String,
    val content: String,
    val createdAt: Long,
    val expiresAt: Long
)

class ApiException(message: String) : Exception(message)

/**
 * 极简 HTTP 客户端：只用 HttpURLConnection + org.json，不额外引入第三方网络库。
 * 接口与 server/index.js 一一对应。
 */
object ApiClient {

    private const val TIMEOUT = 15000

    private suspend fun call(
        context: Context,
        method: String,
        path: String,
        body: JSONObject? = null,
        needAuth: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val base = SessionStore.server(context)
        if (base.isBlank()) {
            throw ApiException("还没有设置交流服务器地址，请到「设置 → 书友交流」里填写")
        }
        val url = URL(base + path)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT
            readTimeout = TIMEOUT
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            if (needAuth) {
                val token = SessionStore.token(context)
                if (token.isBlank()) throw ApiException("请先登录")
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText).orEmpty()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                throw ApiException(
                    if (!message.isNullOrBlank()) message
                    else "服务器返回 $code，请检查地址是否正确"
                )
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException("连不上服务器：${e.message ?: "网络错误"}")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun register(context: Context, username: String, password: String): JSONObject =
        call(context, "POST", "/api/register", JSONObject().put("username", username).put("password", password))

    suspend fun login(context: Context, username: String, password: String): JSONObject =
        call(context, "POST", "/api/login", JSONObject().put("username", username).put("password", password))

    suspend fun posts(context: Context): List<Post> {
        val json = call(context, "GET", "/api/posts")
        val array = json.optJSONArray("posts") ?: return emptyList()
        val list = ArrayList<Post>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            list += Post(
                id = item.optString("id"),
                author = item.optString("author"),
                content = item.optString("content"),
                createdAt = item.optLong("createdAt"),
                expiresAt = item.optLong("expiresAt")
            )
        }
        return list
    }

    suspend fun createPost(context: Context, content: String): Post? {
        val json = call(
            context, "POST", "/api/posts",
            JSONObject().put("content", content),
            needAuth = true
        )
        val item = json.optJSONObject("post") ?: return null
        return Post(
            id = item.optString("id"),
            author = item.optString("author"),
            content = item.optString("content"),
            createdAt = item.optLong("createdAt"),
            expiresAt = item.optLong("expiresAt")
        )
    }

    suspend fun deletePost(context: Context, id: String) {
        call(context, "DELETE", "/api/posts/$id", needAuth = true)
    }
}
