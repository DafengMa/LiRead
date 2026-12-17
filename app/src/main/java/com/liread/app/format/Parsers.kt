package com.liread.app.format

import android.content.Context
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.commonmark.parser.Parser
import org.commonmark.renderer.text.TextContentRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser as JsoupParser
import java.io.File
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipFile

/** 目录项：章节名 + 在全书纯文本中的起始偏移 */
data class Chapter(val title: String, val offset: Int)

/** 解析结果：统一成一份纯文本 + 目录 */
data class ParsedBook(
    val title: String,
    val author: String = "",
    val text: String,
    val chapters: List<Chapter> = emptyList()
)

private val BLOCK_TAGS = setOf(
    "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr", "td", "th",
    "section", "article", "blockquote", "pre", "figcaption", "dt", "dd", "ul", "ol", "table"
)

private val CHAPTER_REGEX = Regex(
    "(?m)^[ \\t　]*(第[0-9０-９一二三四五六七八九十百千万零〇两]{1,8}[章节回卷集部篇][^\\n]{0,40})$"
)

object TextUtil {

    fun decodeStrict(bytes: ByteArray, charset: Charset): String {
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }

    /** 智能识别编码：先按 UTF-8 严格解码，失败则回退 GBK（大量中文 txt 是 GBK） */
    fun readTextSmart(file: File): String {
        var bytes = file.readBytes()
        // 去掉 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            bytes = bytes.copyOfRange(3, bytes.size)
        }
        val text = try {
            decodeStrict(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            try {
                String(bytes, Charset.forName("GBK"))
            } catch (ignore: Exception) {
                String(bytes, Charsets.ISO_8859_1)
            }
        }
        return clean(text)
    }

    fun clean(text: String): String = text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace("\u0000", "")
        .replace(Regex("[ \\t　]+\\n"), "\n")
        .replace(Regex("\\n{4,}"), "\n\n\n")
        .trim()

    /** HTML → 保留段落换行的纯文本 */
    fun htmlToText(html: String): String {
        val doc = Jsoup.parse(html)
        doc.select("script, style, head, nav, svg").remove()
        val body = doc.body() ?: return ""
        val sb = StringBuilder()
        walk(body, sb)
        return clean(sb.toString())
    }

    private fun walk(element: Element, sb: StringBuilder) {
        for (node in element.childNodes()) {
            if (node is TextNode) {
                sb.append(node.text())
            } else if (node is Element) {
                val tag = node.tagName().lowercase()
                if (tag == "br") {
                    sb.append('\n')
                    continue
                }
                val isBlock = tag in BLOCK_TAGS
                if (isBlock) sb.append("\n\n")
                walk(node, sb)
                if (isBlock) sb.append("\n\n")
            }
        }
    }

    /** 从纯文本里用正则识别中文章节，生成目录 */
    fun detectChapters(text: String): List<Chapter> {
        val result = ArrayList<Chapter>()
        for (m in CHAPTER_REGEX.findAll(text)) {
            val title = m.groupValues[1].trim()
            if (title.isEmpty()) continue
            if (result.isNotEmpty() && m.range.first - result.last().offset < 200) continue
            result.add(Chapter(title, m.range.first))
            if (result.size >= 2000) break
        }
        return if (result.size >= 2) result else emptyList()
    }
}

object TxtParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val text = TextUtil.readTextSmart(file)
        val title = firstMeaningfulLine(text).ifBlank { fallbackTitle }
        return ParsedBook(
            title = title,
            text = text,
            chapters = TextUtil.detectChapters(text)
        )
    }

    private fun firstMeaningfulLine(text: String): String =
        text.lineSequence().take(8).map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it.length <= 40 } ?: ""
}

object HtmlParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val raw = TextUtil.readTextSmart(file)
        return fromHtml(raw, fallbackTitle)
    }

    fun fromHtml(raw: String, fallbackTitle: String): ParsedBook {
        val doc = Jsoup.parse(raw)
        val title = doc.title().ifBlank { fallbackTitle }
        val text = TextUtil.htmlToText(raw)
        return ParsedBook(title, "", text, TextUtil.detectChapters(text))
    }
}

object MarkdownParser {
    fun parse(file: File, fallbackTitle: String): ParsedBook {
        val source = TextUtil.readTextSmart(file)
        val node = Parser.builder().build().parse(source)
        val plain = TextContentRenderer.builder().build().render(node)
        val text = TextUtil.clean(plain)
        return ParsedBook(fallbackTitle, "", text, buildChapters(source, text))
    }

    /** markdown 用标题做目录，比正则更准确 */
    private fun buildChapters(source: String, text: String): List<Chapter> {
        val chapters = ArrayList<Chapter>()
        var cursor = 0
        source.lineSequence().forEach { line ->
            val m = Regex("^\\s{0,3}(#{1,6})\\s+(.{1,80})$").find(line)
            if (m != null) {
                val title = m.groupValues[2].trim()
                val idx = text.indexOf(title, cursor)
                if (idx >= 0) {
                    chapters.add(Chapter(title, idx))
                    cursor = idx + title.length
                }
            }
        }
        return if (chapters.size >= 2) chapters else TextUtil.detectChapters(text)
    }
}

object EpubParser {

    fun parse(file: File, fallbackTitle: String): ParsedBook {
        ZipFile(file).use { zip ->
            val opfPath = readOpfPath(zip) ?: return ParsedBook(fallbackTitle, "", "")
            val opfEntry = zip.getEntry(opfPath) ?: return ParsedBook(fallbackTitle, "", "")
            val opf = zip.getInputStream(opfEntry).use {
                Jsoup.parse(it.readBytes().toString(Charsets.UTF_8), "", JsoupParser.xmlParser())
            }

            val title = opf.getElementsByTag("dc:title").firstOrNull()?.text()
                ?.takeIf { it.isNotBlank() } ?: fallbackTitle
            val author = opf.getElementsByTag("dc:creator").firstOrNull()?.text().orEmpty()

            val manifest = HashMap<String, String>()
            opf.getElementsByTag("item").forEach { item ->
                manifest[item.attr("id")] = item.attr("href")
            }
            val order = opf.getElementsByTag("itemref").map { it.attr("idref") }

            val baseDir = opfPath.substringBeforeLast('/', "")
            val sb = StringBuilder()
            val chapters = ArrayList<Chapter>()
            var chapterTitle = ""

            order.forEachIndexed { index, idref ->
                val href = manifest[idref] ?: return@forEachIndexed
                val path = resolvePath(baseDir, decodeUrl(href))
                val entry = zip.getEntry(path) ?: zip.getEntry(decodeUrl(path)) ?: return@forEachIndexed
                val html = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                val doc = Jsoup.parse(html)

                var heading = doc.selectFirst("h1, h2, h3, title")?.text()?.trim().orEmpty()
                if (heading.length > 60) heading = heading.take(60)
                if (heading.isBlank()) heading = "第 ${index + 1} 节"
                chapterTitle = heading

                val body = TextUtil.htmlToText(html)
                if (body.isBlank()) return@forEachIndexed

                if (sb.isNotEmpty()) sb.append("\n\n")
                chapters.add(Chapter(chapterTitle, sb.length))
                sb.append(chapterTitle).append("\n\n").append(body)
            }

            val text = TextUtil.clean(sb.toString())
            val finalChapters = if (chapters.size >= 2) chapters else TextUtil.detectChapters(text)
            return ParsedBook(title, author, text, finalChapters)
        }
    }

    private fun readOpfPath(zip: ZipFile): String? {
        val entry = zip.getEntry("META-INF/container.xml") ?: return null
        val doc = zip.getInputStream(entry).use {
            Jsoup.parse(it.readBytes().toString(Charsets.UTF_8), "", JsoupParser.xmlParser())
        }
        return doc.getElementsByTag("rootfile").firstOrNull()?.attr("full-path")
    }

    private fun decodeUrl(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: Exception) {
        s
    }

    private fun resolvePath(baseDir: String, href: String): String {
        val segments = ArrayList<String>()
        (baseDir.split('/') + href.split('/')).forEach { part ->
            when (part) {
                "", "." -> Unit
                ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.size - 1)
                else -> segments.add(part)
            }
        }
        return segments.joinToString("/")
    }
}

object PdfParser {
    fun parse(context: Context, file: File, fallbackTitle: String): ParsedBook {
        PDDocument.load(file).use { doc ->
            val stripper = PDFTextStripper()
            stripper.lineSeparator = "\n"
            val text = TextUtil.clean(stripper.getText(doc))
            return ParsedBook(fallbackTitle, "", text, TextUtil.detectChapters(text))
        }
    }
}

object BookParserFactory {

    fun parse(context: Context, file: File, fallbackTitle: String = file.nameWithoutExtension): ParsedBook {
        val ext = file.extension.lowercase()
        return try {
            when (ext) {
                "txt", "text", "log" -> TxtParser.parse(file, fallbackTitle)
                "epub" -> EpubParser.parse(file, fallbackTitle)
                "html", "htm", "xhtml" -> HtmlParser.parse(file, fallbackTitle)
                "md", "markdown" -> MarkdownParser.parse(file, fallbackTitle)
                "pdf" -> PdfParser.parse(context, file, fallbackTitle)
                else -> TxtParser.parse(file, fallbackTitle)
            }
        } catch (e: Exception) {
            // 解析失败也不让导入流程崩掉：至少存下能读到的文本
            val raw = runCatching { TextUtil.readTextSmart(file) }.getOrDefault("")
            ParsedBook(fallbackTitle, "", raw)
        }
    }
}