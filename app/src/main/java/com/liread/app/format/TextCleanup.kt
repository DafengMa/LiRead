package com.liread.app.format

import android.graphics.Rect

/**
 * 去掉 PDF 里的「非正文」内容：页码、页眉、页脚。
 *
 * 用在两处：
 *  - OCR 转 EPUB 时，逐页识别完先清页码，再拼正文；
 *  - PDF 原版页朗读时，抽出来的文字同样先清一遍，免得一直念页码、书名。
 *
 * 判断规则有三类：
 *  1. 形状规则：整行就是「12」「- 12 -」「第 12 页」「12 / 386」「Page 12 of 20」这种；
 *  2. 位置规则（只有 OCR 有行坐标时可用）：落在页面上下边缘 7% 内、且含数字的短行，
 *     基本就是页码或页脚，直接丢掉——这条对付「页面上只有页码、没有重复页眉」的书最有效；
 *  3. 重复规则：同一行短文字在多数页面上重复出现（书眉通常是书名或章节名），跨页统计后删掉。
 */
object TextCleanup {

    private const val MAX_ARTIFACT_LENGTH = 40

    /** 页面上下各 7% 视作页边，页码/页脚基本都在这里面 */
    private const val EDGE_RATIO = 0.07f

    // 页码周围常见的装饰字符
    private const val P = "\\s\\-—–─·•.．,，、:：;；!！?？\\[\\]【】()（）<>《》\"'“”‘’…|/／"

    private val PAGE_NUMBER_PATTERNS = listOf(
        // 纯数字，前后可以有任意装饰符：12、- 12 -、·12·、【12】、(12)、12.、12、
        Regex("^[$P]*[0-9０-９]{1,4}[$P]*$"),
        // 12 / 386、12-386、12—386
        Regex("^[$P]{0,3}[0-9０-９]{1,4}\\s*[/／\\-—–]\\s*[0-9０-９]{1,4}[$P]{0,3}$"),
        // 第 12 页 / 第 12 页 共 386 页 / 第12页/共386页 / 第十二页
        Regex(
            "^\\s*第\\s*[0-9０-９一二三四五六七八九十百千零〇两]{1,6}\\s*[页葉]" +
                "(\\s*[/／,，、]?\\s*共?\\s*[0-9０-９一二三四五六七八九十百千零〇两]{1,6}\\s*[页葉])?\\s*$"
        ),
        // Page 12 / Page 12 of 386 / p.12 / p12 / pg 12
        Regex(
            "^\\s*(page|pg|p)\\s*\\.?\\s*[0-9]{1,4}(\\s*(of|/)\\s*[0-9]{1,4})?\\s*$",
            RegexOption.IGNORE_CASE
        ),
        // 罗马数字页码 I、iv、XII
        Regex("^\\s*[ivxlcdmIVXLCDM]{1,6}\\s*$")
    )

    /** 整行是否只是页码 */
    fun isPageNumber(line: String): Boolean {
        val text = line.trim()
        if (text.isEmpty() || text.length > 24) return false
        return PAGE_NUMBER_PATTERNS.any { it.matches(text) }
    }

    // 行内出现的页码片段：第 12 页 / 第12页 共386页 / 共 386 页 / Page 12 / 12/386
    private val PAGE_TOKEN = Regex(
        "(第\\s*[0-9０-９一二三四五六七八九十百千零〇两]{1,6}\\s*[页葉]" +
            "(\\s*[/／,，、]?\\s*共?\\s*[0-9０-９]{1,6}\\s*[页葉])?" +
            "|共\\s*[0-9０-９]{1,6}\\s*[页葉]" +
            "|page\\s*\\.?\\s*[0-9]{1,4}(\\s*(of|/)\\s*[0-9]{1,4})?" +
            "|[0-9]{1,4}\\s*[/／]\\s*[0-9]{1,4})",
        RegexOption.IGNORE_CASE
    )

    /**
     * 整行是否属于页眉页脚类内容。
     *
     * 除了「整行就是页码」，还处理页码和书名/页脚挤在同一行的情况，
     * 例如「第 12 页 · 某某文集」——OCR 常把页脚连成一行，只判断整行会漏。
     * 条件是：页码片段出现在行首或行尾，且去掉页码后剩下的字很少（≤6 个字）。
     */
    fun isArtifactText(line: String): Boolean {
        val text = line.trim()
        if (text.isEmpty()) return false
        if (isPageNumber(text)) return true
        if (text.length > 30) return false

        val matches = PAGE_TOKEN.findAll(text).toList()
        if (matches.isEmpty()) return false
        val covered = matches.sumOf { it.value.trim().length }
        if (text.length - covered > 6) return false

        val atStart = matches.first().range.first == 0
        val atEnd = matches.last().range.last >= text.length - 4
        return atStart || atEnd
    }

    /**
     * 结合位置判断某一行是不是页码 / 页脚。
     *
     * @param box 该行在页面位图中的包围盒（ML Kit 给的），拿不到时传 null
     * @param pageHeight 页面位图高度
     */
    fun isArtifactLine(text: String, box: Rect?, pageHeight: Int): Boolean {
        if (isArtifactText(text)) return true
        if (box == null || pageHeight <= 0) return false

        val ratio = box.exactCenterY().toFloat() / pageHeight.toFloat()
        val inEdgeBand = ratio < EDGE_RATIO || ratio > (1f - EDGE_RATIO)
        if (!inEdgeBand) return false

        // 页边上的短行，只要含数字就当页码/页脚处理（例如「3」「· 3 ·」「3 / 386」「第3页」）
        val trimmed = text.trim()
        if (trimmed.length > 24) return false
        val digits = trimmed.count { it.isDigit() || it in '０'..'９' }
        return digits > 0
    }

    /**
     * 逐页清洗。pages 为「页序号(从 1 开始) → 原始文字」。
     * 返回去掉页码、页眉页脚、空页后的结果。
     */
    fun cleanPages(pages: List<Pair<Int, String>>): List<OcrPage> {
        if (pages.isEmpty()) return emptyList()

        // ---- 1. 统计跨页重复的短行（书眉 / 页脚通常是同一句反复出现） ----
        val seenOnPages = HashMap<String, Int>()
        pages.forEach { (_, text) ->
            val uniq = HashSet<String>()
            text.lineSequence().forEach { raw ->
                val line = raw.trim()
                if (line.isNotEmpty() && line.length <= MAX_ARTIFACT_LENGTH) uniq.add(normalize(line))
            }
            uniq.forEach { seenOnPages[it] = (seenOnPages[it] ?: 0) + 1 }
        }
        val threshold = maxOf(3, (pages.size * 0.4f).toInt())
        val repeated = seenOnPages.filter { it.value >= threshold }.keys

        // ---- 2. 逐页删行 ----
        val result = ArrayList<OcrPage>(pages.size)
        pages.forEach { (number, text) ->
            val kept = ArrayList<String>()
            text.lineSequence().forEach { raw ->
                val line = raw.trim()
                when {
                    line.isEmpty() -> {
                        // 连续空行只留一个
                        if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept.add("")
                    }
                    isArtifactText(line) -> Unit
                    normalize(line) in repeated -> Unit
                    else -> kept.add(line)
                }
            }
            while (kept.isNotEmpty() && kept.last().isEmpty()) kept.removeAt(kept.size - 1)
            val cleaned = kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
            if (cleaned.isNotEmpty()) result.add(OcrPage(number, cleaned))
        }
        return result
    }

    /** 单页清洗（PDF 朗读用）：只删页码，不参与跨页统计 */
    fun cleanPageText(text: String): String {
        val kept = ArrayList<String>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty()) {
                if (kept.isNotEmpty() && kept.last().isNotEmpty()) kept.add("")
            } else if (!isArtifactText(line)) {
                kept.add(line)
            }
        }
        while (kept.isNotEmpty() && kept.last().isEmpty()) kept.removeAt(kept.size - 1)
        return kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun normalize(line: String): String =
        line.replace(Regex("\\s+"), " ").replace(Regex("[0-9０-９]{1,4}"), "#").trim()
}
