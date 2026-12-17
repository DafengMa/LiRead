package com.liread.app.reader

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.widget.Toast
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.data.Book
import com.liread.app.data.Graph
import com.liread.app.ui.LiReadGreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/**
 * PDF 阅读页：**用原书的页面位图显示**，不做文字重排。
 *
 * 所以「导入 PDF」看到的就是 PDF 原样的版式；只有你主动点「转成 EPUB（OCR）」
 * 才会额外生成一本可搜索/可朗读的文字版。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderView(
    book: Book,
    initialPage: Int,
    onBack: () -> Unit,
    onConverted: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source = remember(book.filePath) { PdfPageSource(book.filePath).also { it.open() } }
    DisposableEffect(source) { onDispose { source.close() } }

    val pageCount = source.pageCount

    var converting by remember { mutableStateOf(false) }
    var donePages by remember { mutableStateOf(0) }
    var totalPages by remember { mutableStateOf(0) }
    var showConvert by remember { mutableStateOf(false) }

    if (pageCount <= 0) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("这个 PDF 打不开", fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "文件可能已损坏或加密。可以回书库长按这本书，用「转为 EPUB（OCR 识别）」试试。",
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = Color(0xFF7C887C)
            )
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onBack) { Text("返回书库", color = LiReadGreen) }
        }
        return
    }

    // 老版本 PDF 的 lastOffset 存的是文字偏移，超出页数就当从第一页开始
    val startPage = if (initialPage in 0 until pageCount) initialPage else 0
    val pagerState = rememberPagerState(
        initialPage = startPage,
        pageCount = { pageCount }
    )

    // 翻页即记住读到第几页
    LaunchedEffect(pagerState, pageCount) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            val progress = ((page + 1).toFloat() / pageCount).coerceIn(0f, 1f)
            Graph.repo.saveProgress(book.id, page, progress)
        }
    }

    fun startConvert() {
        if (converting) return
        converting = true
        donePages = 0
        totalPages = 0
        scope.launch {
            try {
                Graph.repo.ocrPdfToEpub(book) { done, total ->
                    donePages = done
                    totalPages = total
                }
                converting = false
                showConvert = false
                Toast.makeText(context, "已生成《${book.title}（OCR 文字版）》，回书库可见", Toast.LENGTH_LONG).show()
                onConverted()
            } catch (e: CancellationException) {
                converting = false
                showConvert = false
                throw e
            } catch (e: Exception) {
                converting = false
                showConvert = false
                Toast.makeText(context, "转换失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF1F2EE))) {
        // ---------- 顶栏 ----------
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFFFBFCF8)).padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = Color(0xFF37402F))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    book.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF37402F),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text("PDF 原版 · 共 $pageCount 页", fontSize = 11.sp, color = Color(0xFF8B978B))
            }
            TextButton(onClick = { showConvert = true }) {
                Text("转成 EPUB", fontSize = 12.sp, color = LiReadGreen)
            }
        }

        // ---------- 页面 ----------
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            beyondBoundsPageCount = 1,
            key = { it }
        ) { index ->
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                val widthPx = constraints.maxWidth
                val bitmap by produceState<Bitmap?>(initialValue = null, index, widthPx) {
                    value = withContext(Dispatchers.IO) { source.render(index, widthPx) }
                }
                val page = bitmap
                if (page != null) {
                    Image(
                        bitmap = page.asImageBitmap(),
                        contentDescription = "第 ${index + 1} 页",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(color = LiReadGreen, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            }
        }

        // ---------- 底部：可拖动进度 + 页码 ----------
        var seekValue by remember { mutableStateOf<Float?>(null) }
        val shownPage = (seekValue ?: (pagerState.currentPage + 1).toFloat()).coerceIn(1f, pageCount.toFloat())
        Column(
            modifier = Modifier.fillMaxWidth().background(Color(0xFFFBFCF8))
                .padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)
        ) {
            Slider(
                value = shownPage,
                onValueChange = { seekValue = it },
                onValueChangeFinished = {
                    val target = ((seekValue ?: shownPage).roundToInt() - 1).coerceIn(0, pageCount - 1)
                    seekValue = null
                    scope.launch { pagerState.scrollToPage(target) }
                },
                valueRange = 1f..pageCount.toFloat(),
                modifier = Modifier.fillMaxWidth().height(26.dp),
                colors = SliderDefaults.colors(
                    thumbColor = LiReadGreen,
                    activeTrackColor = LiReadGreen,
                    inactiveTrackColor = Color(0xFFE2E8DC)
                )
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "第 ${shownPage.roundToInt()} 页 / 共 $pageCount 页",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF37402F)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "${(shownPage / pageCount * 100).toInt()}%",
                    fontSize = 12.sp,
                    color = LiReadGreen,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
                    enabled = pagerState.currentPage > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一页", tint = Color(0xFF37402F))
                }
                IconButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(pageCount - 1)) } },
                    enabled = pagerState.currentPage < pageCount - 1,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一页", tint = Color(0xFF37402F))
                }
            }
        }
    }

    // ---------- 主动转换确认 ----------
    if (showConvert && !converting) {
        AlertDialog(
            onDismissRequest = { showConvert = false },
            title = { Text("把这本书转成 EPUB？") },
            text = {
                Text(
                    "会用 OCR 逐页识别文字，生成一本新的「（OCR 文字版）」，可以搜索、划重点、朗读。\n原 PDF 保持不变。\n\n页数多时需要几分钟。",
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                TextButton(onClick = { startConvert() }) { Text("开始转换", color = LiReadGreen) }
            },
            dismissButton = {
                TextButton(onClick = { showConvert = false }) { Text("取消") }
            }
        )
    }

    if (converting) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("OCR 转换为 EPUB") },
            text = {
                Column {
                    Text(
                        "《${book.title}》",
                        fontSize = 13.sp,
                        color = Color(0xFF6B776B),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { if (totalPages > 0) donePages.toFloat() / totalPages else 0f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = LiReadGreen,
                        trackColor = Color(0xFFE2E8DC)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (totalPages > 0) "正在识别第 ${(donePages + 1).coerceAtMost(totalPages)} / $totalPages 页…" else "正在准备…",
                        fontSize = 12.sp,
                        color = Color(0xFF7C887C)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { converting = false }) { Text("后台继续", color = LiReadGreen) }
            }
        )
    }
}

/**
 * PDF 页面渲染器：同一时间只开一页，渲染结果缓存最近几页。
 */
private class PdfPageSource(private val path: String) {

    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val cache = LinkedHashMap<Int, Bitmap>(CACHE_SIZE, 0.75f, true)

    val pageCount: Int get() = renderer?.pageCount ?: 0

    fun open(): Boolean {
        close()
        return try {
            val fd = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor = fd
            renderer = PdfRenderer(fd)
            true
        } catch (e: Exception) {
            close()
            false
        }
    }

    @Synchronized
    fun render(index: Int, width: Int): Bitmap? {
        cache[index]?.let { return it }
        val engine = renderer ?: return null
        if (index < 0 || index >= engine.pageCount || width <= 0) return null
        return try {
            val page = engine.openPage(index)
            try {
                val w = width.coerceAtLeast(240)
                val h = (w * page.height.toFloat() / page.width.toFloat()).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(AndroidColor.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                // 只保留最近几页，超出就丢掉引用（交给 GC，避免回收正在显示的位图）
                while (cache.size >= CACHE_SIZE) {
                    val eldestKey = cache.keys.firstOrNull() ?: break
                    cache.remove(eldestKey)
                }
                cache[index] = bitmap
                bitmap
            } finally {
                page.close()
            }
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun close() {
        cache.clear()
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
        renderer = null
        descriptor = null
    }

    private companion object {
        const val CACHE_SIZE = 4
    }
}