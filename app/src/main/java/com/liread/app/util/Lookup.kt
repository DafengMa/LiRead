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

    /** 是否含有汉字：用于决定查中文词典还是英英词典 */
    private fun hasChinese(text: String): Boolean =
        text.any { it.code in 0x3400..0x9FFF }

    /** 有道词典：中英文单词、短语都能查 */
    fun openDictionary(context: Context, word: String) {
        val w = word.trim().take(60)
        if (w.isEmpty()) return
        val lang = if (hasChinese(w)) "zh" else "en"
        val url = "https://dict.youdao.com/result?word=${encode(w)}&lang=$lang"
        openUrl(context, url)
    }

    /** 海词：中文释义、例句比较全 */
    fun openHaiCi(context: Context, word: String) {
        val w = word.trim().take(60)
        if (w.isEmpty()) return
        openUrl(context, "https://dict.cn/${encode(w)}")
    }

    /** 剑桥词典：英文词查英英释义与用法 */
    fun openCambridge(context: Context, word: String) {
        val w = word.trim().take(60)
        if (w.isEmpty()) return
        val lang = if (hasChinese(w)) "chinese-simplified" else "english"
        openUrl(context, "https://dictionary.cambridge.org/dictionary/$lang/${encode(w)}")
    }

    /** 必应搜索：适合搜索句子、人名、背景知识 */
    fun webSearch(context: Context, query: String) {
        val q = query.trim().take(120)
        if (q.isEmpty()) return
        openUrl(context, "https://www.bing.com/search?q=${encode(q)}")
    }

    /** 百度搜索 */
    fun openBaidu(context: Context, query: String) {
        val q = query.trim().take(120)
        if (q.isEmpty()) return
        openUrl(context, "https://www.baidu.com/s?wd=${encode(q)}")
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