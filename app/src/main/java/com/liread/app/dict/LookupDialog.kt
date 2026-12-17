package com.liread.app.dict

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.ui.LiReadGreen
import com.liread.app.ui.LiReadGreenSoft
import com.liread.app.util.Lookup

/**
 * 查词弹窗：先给内置离线词典的结果，下方再给「有道词典 / 必应 / 复制 / 分享」。
 */
@Composable
fun LookupDialog(word: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var loading by remember(word) { mutableStateOf(true) }
    var entries by remember(word) { mutableStateOf<List<DictionaryStore.Entry>>(emptyList()) }
    var imported by remember(word) { mutableStateOf(0) }
    var builtIndex by remember(word) { mutableStateOf(false) }

    LaunchedEffect(word) {
        val store = DictionaryStore.get(context)
        builtIndex = !store.isBuilt()
        entries = store.lookup(word) { imported = it }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("「${word.trim()}」", fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text("内置词典 · 离线可用", fontSize = 11.sp, color = Color(0xFF8B978B))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                when {
                    loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = LiReadGreen
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (builtIndex) "首次使用，正在本地建立词典索引…（已处理 $imported 条）"
                                else "查询中…",
                                fontSize = 12.sp,
                                color = Color(0xFF6B776B)
                            )
                        }
                    }

                    entries.isEmpty() -> {
                        Text(
                            "内置词典没有收录这个词。\n可以用下面的在线词典或网页搜索。",
                            fontSize = 13.sp,
                            color = Color(0xFF6B776B),
                            lineHeight = 20.sp
                        )
                    }

                    else -> {
                        entries.forEachIndexed { index, entry ->
                            if (index > 0) {
                                HorizontalDivider(
                                    color = Color(0xFFF0F3EE),
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    entry.simplified,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF22281F)
                                )
                                if (entry.traditional.isNotBlank() && entry.traditional != entry.simplified) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(entry.traditional, fontSize = 12.sp, color = Color(0xFF9AA79A))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    entry.pinyin,
                                    fontSize = 12.sp,
                                    color = LiReadGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            entry.defs.take(6).forEach { def ->
                                Text(
                                    "· $def",
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    color = Color(0xFF3B4536)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = Color(0xFFF0F3EE))
                Spacer(Modifier.height(10.dp))
                Row {
                    OnlineChip("有道词典") { Lookup.openDictionary(context, word); onDismiss() }
                    Spacer(Modifier.width(8.dp))
                    OnlineChip("网页搜索") { Lookup.webSearch(context, word); onDismiss() }
                    Spacer(Modifier.width(8.dp))
                    OnlineChip("复制") { Lookup.copy(context, word); onDismiss() }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun OnlineChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 12.sp,
        color = Color(0xFF3C4A2F),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(LiReadGreenSoft)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick)
    )
}