package com.liread.app.net

import android.content.Context

/**
 * 账号与交流服务器的本地配置。
 *
 * 交流板块默认连接官方服务器（[DEFAULT_SERVER]），开箱即用；
 * 有自己部署需求的书友可以在「设置 → 书友交流」里改成自己的地址。
 */
object SessionStore {

    /**
     * 官方交流服务器。挂在国内可直连的 Railway 上，数据存放在 Cloudflare D1。
     * 换服务器时只改这一处。
     */
    const val DEFAULT_SERVER = "https://liread-api-production.up.railway.app"

    private const val PREF = "community"
    private const val KEY_SERVER = "server_url"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER = "username"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 当前使用的服务器地址；用户没填过时回落到官方服务器。 */
    fun server(context: Context): String {
        val saved = prefs(context).getString(KEY_SERVER, "").orEmpty()
        return if (saved.isBlank()) DEFAULT_SERVER else saved
    }

    fun setServer(context: Context, url: String) {
        val normalized = normalize(url)
        prefs(context).edit().putString(KEY_SERVER, normalized).apply()
    }

    /** 恢复到官方服务器。 */
    fun resetServer(context: Context) {
        prefs(context).edit().remove(KEY_SERVER).apply()
    }

    fun normalize(url: String): String {
        var text = url.trim()
        if (text.isEmpty()) return ""
        if (!text.startsWith("http://") && !text.startsWith("https://")) text = "https://$text"
        return text.trimEnd('/')
    }

    fun token(context: Context): String = prefs(context).getString(KEY_TOKEN, "").orEmpty()

    fun username(context: Context): String = prefs(context).getString(KEY_USER, "").orEmpty()

    fun isLoggedIn(context: Context): Boolean = token(context).isNotEmpty()

    fun saveSession(context: Context, token: String, username: String) {
        prefs(context).edit().putString(KEY_TOKEN, token).putString(KEY_USER, username).apply()
    }

    fun clearSession(context: Context) {
        prefs(context).edit().remove(KEY_TOKEN).remove(KEY_USER).apply()
    }
}
