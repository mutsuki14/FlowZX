package com.flowzx.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.LogExport
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors

private enum class LogFilter(val label: String, val levels: Set<String>?) {
    ALL("全部", null),
    WARN("警告及错误", setOf("WARN", "ERROR")),
    ERROR("仅错误", setOf("ERROR"))
}

@Composable
fun LogsScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val logs by repository.logs.collectAsState()
    var filter by remember { mutableStateOf(LogFilter.ALL) }
    var query by remember { mutableStateOf("") }
    val visible = remember(logs, filter, query) {
        val q = query.trim()
        logs.filter { (filter.levels == null || it.level in filter.levels!!) && (q.isEmpty() || it.message.contains(q, true)) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("运行日志", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${visible.size} / ${logs.size} 条记录", fontSize = 12.sp, color = c.fgFaint)
            }
            IconButton(enabled = visible.isNotEmpty(), onClick = {
                clipboard.setText(AnnotatedString(LogExport.format(visible)))
                repository.notify("已复制 ${visible.size} 条日志")
            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = "复制日志", tint = c.fgDim) }
            IconButton(enabled = visible.isNotEmpty(), onClick = {
                runCatching { LogExport.share(context, visible) }
                    .onFailure { repository.notify("导出失败：${it.message}") }
            }) { Icon(Icons.Rounded.Share, contentDescription = "导出日志", tint = c.fgDim) }
            IconButton(onClick = { repository.clearLogs() }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空日志", tint = c.fgDim)
            }
        }

        ConduitSegmentedControl(
            items = LogFilter.entries,
            selected = filter,
            labelOf = { it.label },
            onSelect = { filter = it }
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索日志", fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        ConduitCard(modifier = Modifier.weight(1f)) {
            if (visible.isEmpty()) {
                Text(if (logs.isEmpty()) "还没有日志" else "没有符合条件的日志", fontSize = 13.sp, color = c.fgFaint)
            }
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(visible.asReversed(), key = { it.id }) { entry ->
                        val levelColor = when (entry.level) {
                            "ERROR" -> c.err
                            "WARN" -> c.warn
                            else -> c.flow
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(entry.timestamp, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgFaint)
                            Text(
                                entry.level,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = levelColor
                            )
                            Text(entry.message, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fg)
                        }
                    }
                }
            }
        }
    }
}
