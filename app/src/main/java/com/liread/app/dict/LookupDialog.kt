package com.liread.app.dict

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
 * 选词后的查词入口：全部走在线词典与网页搜索，不在本地内置词库。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LookupDialog(word: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val query = word.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    "「${query}」",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text("在线查询", fontSize = 11.sp, color = Color(0xFF8B978B))
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "选择要用哪个词典或搜索引擎：",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFF3B4536)
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OnlineChip("有道词典") { Lookup.openDictionary(context, query); onDismiss() }
                    OnlineChip("海词") { Lookup.openHaiCi(context, query); onDismiss() }
                    OnlineChip("剑桥英英") { Lookup.openCambridge(context, query); onDismiss() }
                    OnlineChip("必应搜索") { Lookup.webSearch(context, query); onDismiss() }
                    OnlineChip("百度搜索") { Lookup.openBaidu(context, query); onDismiss() }
                    OnlineChip("复制") { Lookup.copy(context, query); onDismiss() }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "将跳转到浏览器或对应的 App。",
                    fontSize = 11.sp,
                    color = Color(0xFF9AA79A)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = LiReadGreen) }
        }
    )
}

@Composable
private fun OnlineChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 13.sp,
        color = Color(0xFF3C4A2F),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(LiReadGreenSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}
