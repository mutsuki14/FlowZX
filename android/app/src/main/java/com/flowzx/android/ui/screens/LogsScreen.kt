package com.flowzx.android.ui.screens

import androidx.annotation.StringRes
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
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.LogExport
import com.flowzx.android.i18n.str
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors

private enum class LogFilter(@StringRes private val labelRes: Int, val levels: Set<String>?) {
    ALL(R.string.all, null),
    WARN(R.string.log_warn, setOf("WARN", "ERROR")),
    ERROR(R.string.log_error, setOf("ERROR"));

    val label: String get() = str(labelRes)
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
                Text(str(R.string.logs_title), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text(str(R.string.log_count, visible.size, logs.size), fontSize = 12.sp, color = c.fgFaint)
            }
            IconButton(enabled = visible.isNotEmpty(), onClick = {
                clipboard.setText(AnnotatedString(LogExport.format(visible)))
                repository.notify(str(R.string.logs_copied, visible.size))
            }) { Icon(Icons.Rounded.ContentCopy, contentDescription = str(R.string.copy_logs), tint = c.fgDim) }
            IconButton(enabled = visible.isNotEmpty(), onClick = {
                runCatching { LogExport.share(context, visible) }
                    .onFailure { repository.notify(str(R.string.export_failed, it.message)) }
            }) { Icon(Icons.Rounded.Share, contentDescription = str(R.string.export_logs), tint = c.fgDim) }
            IconButton(onClick = { repository.clearLogs() }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = str(R.string.clear_logs), tint = c.fgDim)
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
            placeholder = { Text(str(R.string.search_logs), fontSize = 13.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        ConduitCard(modifier = Modifier.weight(1f)) {
            if (visible.isEmpty()) {
                Text(if (logs.isEmpty()) str(R.string.no_logs) else str(R.string.no_matching_logs), fontSize = 13.sp, color = c.fgFaint)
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
