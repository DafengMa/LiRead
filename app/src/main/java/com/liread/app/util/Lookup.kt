package com.liread.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URLEncoder

/**
 * 选词后的外部查询：中英词典 / 网页搜索 / 分享。
 */
object Lookup {

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")

    /** 有道词典：中英文单词、短语都能查 */
    fun openDictionary(context: Context, word: String) {
        val w = word.trim().take(60)
        if (w.isEmpty()) return
        val url = "https://dict.youdao.com/result?word=${encode(w)}&lang=en"
        openUrl(context, url)
    }

    /** 必应搜索：适合搜索句子、人名、背景知识 */
    fun webSearch(context: Context, query: String) {
        val q = query.trim().take(120)
        if (q.isEmpty()) return
        openUrl(context, "https://www.bing.com/search?q=${encode(q)}")
    }

    fun openUrl(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "没有找到可用的浏览器", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "分享到"))
    }

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("LiRead", text))
        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
    }
}