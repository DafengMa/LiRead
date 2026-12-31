package com.liread.app.format

/**
 * 去掉 PDF 里的「非正文」内容：页码、页眉、页脚。
 *
 * 用在两处：
 *  - OCR 转 EPUB 时，逐页识别完先把页码和页眉清掉，再拼成正文；
 *  - PDF 原版页朗读时，抽出来的文字同样先清一遍，免得一直念页码、书名。
 *
 * 判断规则有两类：
 *  1. 形状规则：整行就是「12」「- 12 -」「第 12 页」「12 / 386」「Page 12 of 20」这种；
 *  2. 重复规则：同一行短文字在多数页面上重复出现（书眉通常是书名或章节名），
 *     跨页统计后整段删掉。第二条是页眉的主要判据。
 */
object TextCleanup {

    private const val MAX_ARTIFACT_LENGTH = 40

    private val PAGE_NUMBER_PATTERNS = listOf(
        // 纯数字，可能带破折号 / 圆点 / 方括号
        Regex("^[\\s\\-—–—─·•.．\\[\\]【】()（）]*[0-9０-９]{1,4}[\\s\\-—–—─·•.．\\[\\]【】()（）]*$"),
        // 第 12 页 / 第 12 页 共 386 页 / 第12页/共386页
        Regex(
            "^\\s*第\\s*[0-9０-９一二三四五六七八九十百千零〇两]{1,6}\\s*页" +
                "(\\s*[/／,，、]?\\s*共?\\s*[0-9０-９一二三四五六七八九十百千零〇两]{1,6}\\s*页)?\\s*$"
        ),
        // 12 / 386、12-386
        Regex("^\\s*[0-9０-９]{1,4}\\s*[/／\\-]\\s*[0-9０-９]{1,4}\\s*$"),
        // Page 12 / Page 12 of 386
        Regex("^\\s*page\\s*[0-9]{1,4}(\\s*(of|/)\\s*[0-9]{1,4})?\\s*$", RegexOption.IGNORE_CASE),
        // 罗马数字页码 I、iv、XII
        Regex("^\\s*[ivxlcdmIVXLCDM]{1,6}\\s*$")
    )

    /** 整行是否只是页码 */
    fun isPageNumber(line: String): Boolean {
        val text = line.trim()
        if (text.isEmpty() || text.length > 24) return false
        return PAGE_NUMBER_PATTERNS.any { it.matches(text) }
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
                    isPageNumber(line) -> Unit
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
            } else if (!isPageNumber(line)) {
                kept.add(line)
            }
        }
        while (kept.isNotEmpty() && kept.last().isEmpty()) kept.removeAt(kept.size - 1)
        return kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private fun normalize(line: String): String =
        line.replace(Regex("\\s+"), " ").replace(Regex("[0-9０-９]{1,4}"), "#").trim()
}
