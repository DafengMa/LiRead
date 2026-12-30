package com.liread.app.net

import android.content.Context

/**
 * 账号与交流服务器的本地配置。
 *
 * 交流板块和注册/登录都依赖用户自己的服务器（源码在工程的 server 目录），
 * 所以这里不预置任何地址，第一次使用时由用户在「设置 → 书友交流」里填写。
 */
object SessionStore {

    private const val PREF = "community"
    private const val KEY_SERVER = "server_url"
    private const val KEY_TOKEN = "token"
    private const val KEY_USER = "username"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun server(context: Context): String = prefs(context).getString(KEY_SERVER, "").orEmpty()

    fun setServer(context: Context, url: String) {
        val normalized = normalize(url)
        prefs(context).edit().putString(KEY_SERVER, normalized).apply()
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
