package com.liread.app.reader

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.widget.Toast
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.VolumeUp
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.data.Book
import com.liread.app.data.Graph
import com.liread.app.ui.LiReadGreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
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
    onConverted: () -> Unit,
    onSwitchToText: () -> Unit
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

    // 缩放比例：全局共用，翻到下一页时沿用同一放大倍数
    val zoomPrefs = remember {
        context.getSharedPreferences("pdf_view", android.content.Context.MODE_PRIVATE)
    }
    var zoom by remember { mutableStateOf(zoomPrefs.getFloat("zoom", 1f).coerceIn(1f, 4f)) }

    // 横屏 / 竖屏：PDF 阅读支持两种方向，选择会被记住；离开 PDF 页面恢复系统默认
    val activity = remember(context) { context.findActivity() }
    var landscape by remember { mutableStateOf(zoomPrefs.getBoolean("landscape", false)) }
    DisposableEffect(activity) {
        if (activity != null) {
            activity.requestedOrientation = if (landscape) {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            } else {
                android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
        }
        onDispose {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(landscape) {
        zoomPrefs.edit().putBoolean("landscape", landscape).apply()
        activity?.requestedOrientation = if (landscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
    val setZoom: (Float) -> Unit = { raw ->
        val value = raw.coerceIn(1f, 4f)
        zoom = value
        zoomPrefs.edit().putFloat("zoom", value).apply()
    }

    // ---------- AI 朗读：原版页是位图，没有文字对象，朗读文字取自 PDF 自己的文字层 ----------
    val tts = remember { TtsController(context) }
    val textSource = remember(book.filePath) { PdfTextSource(book.filePath) }
    var ttsPanel by remember { mutableStateOf(false) }
    var autoRead by remember { mutableStateOf(false) }
    var rate by remember { mutableFloatStateOf(zoomPrefs.getFloat("tts_rate", 1f).coerceIn(0.5f, 2.5f)) }
    var volume by remember { mutableFloatStateOf(zoomPrefs.getFloat("tts_volume", 1f).coerceIn(0f, 1f)) }
    var spokenText by remember { mutableStateOf("") }
    var noTextPage by remember { mutableStateOf(false) }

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

    // 横屏：把整本书的页面竖着摞成一叠连续滚动，前一页读完自然接上下一页，不用手动翻
    // 竖屏：仍是一页一翻（左右滑动翻页，页内上下滑动看整页）
    val configuration = LocalConfiguration.current
    val continuous = configuration.screenWidthDp > configuration.screenHeightDp
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startPage)

    val currentPage: Int =
        if (continuous) listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1)
        else pagerState.currentPage

    suspend fun goToPage(index: Int) {
        val target = index.coerceIn(0, pageCount - 1)
        if (continuous) listState.animateScrollToItem(target) else pagerState.animateScrollToPage(target)
    }

    // 横竖屏切换时，把另一套滚动容器对齐到同一页
    var layoutReady by remember { mutableStateOf(false) }
    LaunchedEffect(continuous) {
        if (layoutReady) {
            if (continuous) {
                listState.scrollToItem(pagerState.currentPage)
            } else {
                pagerState.scrollToPage(listState.firstVisibleItemIndex.coerceIn(0, pageCount - 1))
            }
        }
        layoutReady = true
    }

    // 翻页即记住读到第几页
    LaunchedEffect(continuous, pageCount) {
        val pages = if (continuous) {
            snapshotFlow { listState.firstVisibleItemIndex }
        } else {
            snapshotFlow { pagerState.currentPage }
        }
        pages.distinctUntilChanged().collect { page ->
            val progress = ((page + 1).toFloat() / pageCount).coerceIn(0f, 1f)
            Graph.repo.saveProgress(book.id, page, progress)
        }
    }

    // 朗读：读当前页的文字层内容，读完自动翻页接着读
    var speakIndex by remember { mutableIntStateOf(-1) }

    fun readPage(index: Int) {
        speakIndex = index
        scope.launch {
            val text = withContext(Dispatchers.IO) { textSource.text(index) }
            if (!autoRead) return@launch   // 取文字期间用户已经按了暂停
            if (text.isBlank()) {
                autoRead = false
                noTextPage = true
                spokenText = ""
                tts.stop()
                Toast.makeText(
                    context,
                    "这一页没有文字层（多半是扫描页），没法朗读；可以点「转成 EPUB」识别成文字版",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }
            noTextPage = false
            spokenText = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(60).orEmpty()
            tts.speak(
                text,
                onRange = { start, end ->
                    val from = start.coerceIn(0, text.length)
                    val to = end.coerceIn(from, text.length)
                    val piece = text.substring(from, to).replace("\n", " ").trim()
                    if (piece.isNotEmpty()) spokenText = piece
                },
                onFinish = {
                    if (autoRead && index + 1 < pageCount) {
                        scope.launch { goToPage(index + 1) }
                    } else if (autoRead) {
                        autoRead = false
                        spokenText = "已经读完整本了"
                    }
                }
            )
        }
    }

    // 自动翻页或手动翻页后，接着读新的一页
    LaunchedEffect(currentPage) {
        if (autoRead && currentPage != speakIndex) readPage(currentPage)
    }

    LaunchedEffect(rate) {
        tts.setRate(rate)
        zoomPrefs.edit().putFloat("tts_rate", rate).apply()
    }
    LaunchedEffect(volume) {
        tts.setVolume(volume)
        zoomPrefs.edit().putFloat("tts_volume", volume).apply()
    }
    DisposableEffect(Unit) {
        onDispose {
            tts.shutdown()
            textSource.close()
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
                Text(
                    when {
                        continuous && zoom > 1.02f -> "横屏连续阅读 · 已放大，可左右拖动看两侧"
                        continuous -> "横屏连续阅读 · 上下滑动，页尾直接接下页"
                        zoom > 1.02f -> "已放大 · 拖上下左右看，翻页用下方箭头"
                        else -> "PDF 原版 · 共 $pageCount 页 · 上下滑动看整页，双击放大"
                    },
                    fontSize = 11.sp,
                    color = Color(0xFF8B978B),
                    maxLines = 2
                )
            }
            if (zoom > 1.01f) {
                Text(
                    "×${String.format(Locale.US, "%.1f", zoom)}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF3C4A2F),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFE8F1E2))
                        .clickable { setZoom(1f) }
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(
                onClick = {
                    ttsPanel = !ttsPanel
                    if (ttsPanel && !autoRead) {
                        autoRead = true
                        readPage(currentPage)
                    }
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.VolumeUp,
                    contentDescription = "AI 朗读",
                    tint = if (autoRead) LiReadGreen else Color(0xFF37402F),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = { landscape = !landscape },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.ScreenRotation,
                    contentDescription = if (landscape) "切换为竖屏" else "切换为横屏",
                    tint = Color(0xFF37402F),
                    modifier = Modifier.size(20.dp)
                )
            }
            TextButton(onClick = onSwitchToText) {
                Text("文字层", fontSize = 12.sp, color = Color(0xFF37402F))
            }
            TextButton(onClick = { showConvert = true }) {
                Text("转成 EPUB", fontSize = 12.sp, color = LiReadGreen)
            }
        }

        // ---------- 页面 ----------
        if (continuous) {
            // 横屏：整本书竖着连续滚动，读到页尾自然接下页
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFFF1F2EE)),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(count = pageCount, key = { it }) { index ->
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val bitmap = rememberPdfPageBitmap(source, index, zoom, constraints.maxWidth)
                        if (bitmap != null) {
                            PdfColumnPage(
                                bitmap = bitmap,
                                zoom = zoom,
                                onZoomChange = setZoom,
                                description = "第 ${index + 1} 页"
                            )
                        } else {
                            // 还没渲染好时先按页面原始比例占位，尽量少出现「撑高又回缩」的跳动
                            val density = LocalDensity.current
                            val estimateAspect = source.pageAspect(index) ?: 1.414f
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(
                                        with(density) {
                                            (constraints.maxWidth * estimateAspect).toDp()
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = LiReadGreen,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                beyondBoundsPageCount = 1,
                // 未放大时左右滑动翻页；放大后左右滑动留给横向滚动，翻页改用底部箭头/进度条
                userScrollEnabled = zoom <= 1.02f,
                key = { it }
            ) { index ->
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF1F2EE))) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val bitmap = rememberPdfPageBitmap(source, index, zoom, constraints.maxWidth)
                        if (bitmap != null) {
                            PdfPageScroll(
                                bitmap = bitmap,
                                zoom = zoom,
                                onZoomChange = setZoom,
                                onTurnPage = { delta ->
                                    scope.launch { goToPage(pagerState.currentPage + delta) }
                                },
                                description = "第 ${index + 1} 页"
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    color = LiReadGreen,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---------- AI 朗读面板 ----------
        if (ttsPanel) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF7FAF3))
                    .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (autoRead) {
                                autoRead = false
                                tts.stop()
                                spokenText = "已暂停"
                            } else {
                                autoRead = true
                                readPage(currentPage)
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            if (autoRead) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (autoRead) "暂停朗读" else "开始朗读",
                            tint = LiReadGreen
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (noTextPage) "本页没有文字层，无法朗读"
                            else if (autoRead) "AI 朗读 · 第 ${(speakIndex + 1).coerceAtLeast(1)} 页 / 共 $pageCount 页"
                            else "AI 朗读 · 已暂停",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (noTextPage) Color(0xFFC0392B) else Color(0xFF37402F)
                        )
                        Text(
                            spokenText.ifBlank { "点播放键从当前页开始朗读，读完自动翻到下一页" },
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = Color(0xFF7C887C),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            autoRead = false
                            tts.stop()
                            spokenText = ""
                            ttsPanel = false
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭朗读面板",
                            tint = Color(0xFF9AA79A),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("语速", fontSize = 11.sp, color = Color(0xFF8B978B), modifier = Modifier.width(28.dp))
                    Slider(
                        value = rate,
                        onValueChange = { rate = it },
                        valueRange = 0.5f..2.5f,
                        modifier = Modifier.weight(1f).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = LiReadGreen,
                            activeTrackColor = LiReadGreen,
                            inactiveTrackColor = Color(0xFFE2E8DC)
                        )
                    )
                    Text(
                        "${String.format(Locale.US, "%.1f", rate)}×",
                        fontSize = 11.sp,
                        color = Color(0xFF37402F),
                        modifier = Modifier.width(34.dp)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("音量", fontSize = 11.sp, color = Color(0xFF8B978B), modifier = Modifier.width(28.dp))
                    Slider(
                        value = volume,
                        onValueChange = { volume = it },
                        valueRange = 0f..1f,
                        modifier = Modifier.weight(1f).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = LiReadGreen,
                            activeTrackColor = LiReadGreen,
                            inactiveTrackColor = Color(0xFFE2E8DC)
                        )
                    )
                    Text(
                        "${(volume * 100).roundToInt()}%",
                        fontSize = 11.sp,
                        color = Color(0xFF37402F),
                        modifier = Modifier.width(34.dp)
                    )
                }
            }
        }

        // ---------- 底部：可拖动进度 + 页码 ----------
        var seekValue by remember { mutableStateOf<Float?>(null) }
        val shownPage = (seekValue ?: (currentPage + 1).toFloat()).coerceIn(1f, pageCount.toFloat())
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
                    scope.launch { goToPage(target) }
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
                    onClick = { scope.launch { goToPage(currentPage - 1) } },
                    enabled = currentPage > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一页", tint = Color(0xFF37402F))
                }
                IconButton(
                    onClick = { scope.launch { goToPage(currentPage + 1) } },
                    enabled = currentPage < pageCount - 1,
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
 * 按当前缩放倍数渲染某一页，宽度取屏幕宽度（放大时按倍数加分辨率，避免糊）。
 */
@Composable
private fun rememberPdfPageBitmap(
    source: PdfPageSource,
    index: Int,
    zoom: Float,
    widthPx: Int
): Bitmap? {
    val quality = when {
        zoom <= 1.3f -> 1f
        zoom <= 2.2f -> 2f
        else -> 3f
    }
    val aspect = source.pageAspect(index) ?: 1.414f
    val maxPixels = 6_000_000f
    val byPixels = kotlin.math.sqrt(maxPixels / aspect)
    val byLongSide = 4096f / aspect
    val targetWidth = minOf(widthPx.toFloat() * quality, byPixels, byLongSide)
        .toInt().coerceAtLeast(240)
    val bitmap by produceState<Bitmap?>(initialValue = null, index, targetWidth) {
        value = withContext(Dispatchers.IO) {
            source.render(index, targetWidth)
        }
    }
    return bitmap
}

/**
 * 横屏连续滚动里的一页：宽度铺满，高度按页面比例自然撑开，
 * 这样上下滑动时前一页末尾直接接上后一页开头，不用手动翻页。
 */
@Composable
private fun PdfColumnPage(
    bitmap: Bitmap,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    description: String
) {
    val density = LocalDensity.current
    val currentZoom = rememberUpdatedState(zoom)
    val hScroll = rememberScrollState()

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val imageWidth = with(density) { (widthPx * zoom).toDp() }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 放大后这一页可以左右拖动看两侧
                .then(if (zoom > 1.02f) Modifier.horizontalScroll(hScroll) else Modifier)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { onZoomChange(if (currentZoom.value > 1.05f) 1f else 2f) }
                    )
                }
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = description,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.width(imageWidth)
            )
        }
    }
}

/**
 * 单页 PDF 的显示方式：**宽度铺满屏幕**，超出的部分上下滑动看。
 *
 * 这是照「按纸书排版阅读」的习惯做的：
 *  - 页面已经按非白像素裁掉了四周空白，所以文字基本顶到屏幕左右边缘；
 *  - 竖屏、横屏都以屏幕宽度定页面大小，横屏能一屏放下更多行，未显示的部分上下滑动；
 *  - 双指 / 双击可以再放大（放大后可以左右滑动看两侧），倍数由外部统一持有，换页沿用。
 */
@Composable
private fun PdfPageScroll(
    bitmap: Bitmap,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onTurnPage: (Int) -> Unit,
    description: String
) {
    val density = LocalDensity.current
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val currentZoom = rememberUpdatedState(zoom)
    val turnThresholdPx = with(density) { 64.dp.toPx() }
    var turnAccum by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val availW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val availH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val imageW = availW * zoom
        val imageH = imageW * bitmap.height.toFloat() / bitmap.width.toFloat()
        val needV = imageH > availH + 1f
        val needH = imageW > availW + 1f

        Box(
            modifier = Modifier
                .fillMaxSize()
                // 高出的部分上下滑动阅读；放大后两侧也能左右滑动
                .then(if (needV) Modifier.verticalScroll(vScroll) else Modifier)
                .then(if (needH) Modifier.horizontalScroll(hScroll) else Modifier)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            onZoomChange(if (currentZoom.value > 1.05f) 1f else 2f)
                        }
                    )
                }
                // 放大后左右滑动：先把当前页左右拖到头，再继续滑就翻到上一页 / 下一页
                .pointerInput(zoom) {
                    if (zoom <= 1.02f) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { turnAccum = 0f },
                        onDragCancel = { turnAccum = 0f },
                        onDragEnd = {
                            if (turnAccum <= -turnThresholdPx) onTurnPage(1)
                            else if (turnAccum >= turnThresholdPx) onTurnPage(-1)
                            turnAccum = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val consumed = hScroll.dispatchRawDelta(dragAmount)
                            if (consumed != 0f) {
                                turnAccum = 0f          // 还在拖动页面内部，不算翻页手势
                            } else {
                                turnAccum += dragAmount // 已经拖到头了，攒够距离就翻页
                            }
                        }
                    )
                }
                // 双指缩放：单指手势留给滚动容器，不再自己算平移，避免和滚动打架
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) {
                                val z = currentZoom.value
                                val next = (z * event.calculateZoom()).coerceIn(1f, 4f)
                                if (next != z) onZoomChange(next)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                                turnAccum = 0f
                            }
                            if (event.changes.none { it.pressed }) break
                        }
                    }
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = description,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.width(with(density) { imageW.toDp() })
            )
        }
    }
}

/**
 * 从 Context 里找到 Activity：切换横竖屏需要调用 Activity.requestedOrientation。
 */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var ctx: android.content.Context? = this
    while (ctx is android.content.ContextWrapper) {
        if (ctx is android.app.Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * PDF 页面渲染器：同一时间只开一页，渲染结果缓存最近几页。
 */
private class PdfPageSource(private val path: String) {

    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private val cache = LinkedHashMap<String, Bitmap>(CACHE_SIZE, 0.75f, true)
    private val aspects = HashMap<Int, Float>()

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

    /** 页面高宽比（height / width）：横屏时用它算「能显示多宽」 */
    @Synchronized
    fun pageAspect(index: Int): Float? {
        aspects[index]?.let { return it }
        val engine = renderer ?: return null
        if (index < 0 || index >= engine.pageCount) return null
        return try {
            val page = engine.openPage(index)
            try {
                val ratio = if (page.width > 0) {
                    page.height.toFloat() / page.width.toFloat()
                } else {
                    1.414f
                }
                aspects[index] = ratio
                ratio
            } finally {
                page.close()
            }
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun render(index: Int, width: Int): Bitmap? {
        val engine = renderer ?: return null
        if (index < 0 || index >= engine.pageCount || width <= 0) return null

        val aspect = pageAspect(index) ?: 1.414f
        // 位图内存上限：约 6M 像素（24MB）。超了先降分辨率，还失败就放弃，绝不把 App 拖崩。
        val maxPixels = 6_000_000f
        var w = minOf(width.toFloat(), kotlin.math.sqrt(maxPixels / aspect), 4096f / aspect)
            .toInt().coerceAtLeast(240)

        // 缓存按「页码 + 渲染宽度」记：横竖屏切换后宽度变了，旧的不能复用
        val key = "$index:$w"
        cache[key]?.let { return it }

        repeat(3) {
            val raw = renderAt(index, w)
            if (raw != null) {
                // 裁掉页面四周的白边，让文字顶到屏幕边缘（不裁的话横屏会有大片空白）
                val cropped = cropMargin(raw)
                if (cropped !== raw) raw.recycle()
                while (cache.size >= CACHE_SIZE) {
                    val eldestKey = cache.keys.firstOrNull() ?: break
                    cache.remove(eldestKey)
                }
                cache[key] = cropped
                return cropped
            }
            w = (w * 2 / 3)
            if (w < 240) return null
        }
        return null
    }

    /**
     * 按「非背景像素包围盒」裁掉四周空白。
     *
     * 关键点是阈值不写死：先统计整页亮度直方图，取最亮的那个峰当纸张底色
     * （扫描件常是偏灰的 240 左右），比底色暗 26 以上才算有字。
     * 这样灰底扫描件也能裁；同时要求每一行/列至少有占页面千分之二比例的暗像素，
     * 单个噪点、细小黑边不会被当成内容把裁剪框撑满。
     *
     * 裁得太狠（某一维只剩不到 1/3）说明判断错了，这种页原样返回，宁可留白也不切掉正文。
     */
    private fun cropMargin(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= 8 || h <= 8) return src

        val row = IntArray(w)

        // ---- 1. 抽样估纸张底色 ----
        val hist = IntArray(64)
        var y = 0
        while (y < h) {
            src.getPixels(row, 0, w, 0, y, w, 1)
            var x = 0
            while (x < w) {
                val p = row[x]
                val lum = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                hist[(lum * 64 / 256).coerceIn(0, 63)]++
                x += 3
            }
            y += 3
        }
        var background = 255
        for (i in 63 downTo 0) {
            if (hist[i] > 0) {
                background = (i * 4) + 2
                break
            }
        }
        val threshold = maxOf(90, background - 26)

        // ---- 2. 逐行逐列统计暗像素 ----
        val rowCount = IntArray(h)
        val colCount = IntArray(w)
        for (yy in 0 until h) {
            src.getPixels(row, 0, w, 0, yy, w, 1)
            var count = 0
            for (x in 0 until w) {
                val p = row[x]
                val alpha = (p ushr 24) and 0xFF
                if (alpha <= 16) continue
                val lum = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
                if (lum < threshold) {
                    count++
                    colCount[x]++
                }
            }
            rowCount[yy] = count
        }

        val minRow = maxOf(2, (w * 0.002f).toInt())
        val minCol = maxOf(2, (h * 0.002f).toInt())

        var top = -1
        var bottom = -1
        for (i in 0 until h) {
            if (rowCount[i] >= minRow) {
                if (top < 0) top = i
                bottom = i
            }
        }
        var left = -1
        var right = -1
        for (i in 0 until w) {
            if (colCount[i] >= minCol) {
                if (left < 0) left = i
                right = i
            }
        }
        if (top < 0 || left < 0) return src

        val padX = maxOf(2, (w * 0.006f).toInt())
        val padY = maxOf(2, (h * 0.006f).toInt())
        val nl = (left - padX).coerceAtLeast(0)
        val nr = (right + padX).coerceAtMost(w - 1)
        val nt = (top - padY).coerceAtLeast(0)
        val nb = (bottom + padY).coerceAtMost(h - 1)
        val cw = nr - nl + 1
        val ch = nb - nt + 1

        if (cw == w && ch == h) return src
        if (cw < w / 3 || ch < h / 3) return src

        return try {
            Bitmap.createBitmap(src, nl, nt, cw, ch)
        } catch (e: Exception) {
            src
        } catch (e: OutOfMemoryError) {
            src
        }
    }

    @Synchronized
    private fun renderAt(index: Int, width: Int): Bitmap? {
        val engine = renderer ?: return null
        return try {
            val page = engine.openPage(index)
            try {
                val w = width.coerceAtLeast(240)
                val h = (w * page.height.toFloat() / page.width.toFloat()).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(AndroidColor.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        } catch (e: OutOfMemoryError) {
            null
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    fun close() {
        cache.clear()
        aspects.clear()
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
        renderer = null
        descriptor = null
    }

    private companion object {
        const val CACHE_SIZE = 4
    }
}