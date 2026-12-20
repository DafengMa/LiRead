package com.liread.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DownloadSite(val name: String, val url: String)

/**
 * 「书籍下载」站点配置：不再预置任何站点，完全由用户自己填写。
 */
object SitesStore {

    private const val PREF = "download_sites"
    private const val KEY = "sites"

    val DEFAULT: List<DownloadSite> = emptyList()

    fun load(context: Context): List<DownloadSite> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
        if (raw.isNullOrBlank()) return DEFAULT
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                DownloadSite(item.optString("name"), item.optString("url"))
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(DEFAULT)
    }

    fun save(context: Context, sites: List<DownloadSite>) {
        val array = JSONArray()
        sites.forEach { site ->
            array.put(JSONObject().put("name", site.name).put("url", site.url))
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, array.toString())
            .apply()
    }
}