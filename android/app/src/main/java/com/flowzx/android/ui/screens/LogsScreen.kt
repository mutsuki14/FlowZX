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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.theme.LocalConduitColors

@Composable
fun LogsScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val logs by repository.logs.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("运行日志", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${logs.size} 条记录", fontSize = 12.sp, color = c.fgFaint)
            }
            IconButton(onClick = { repository.clearLogs() }) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = "清空日志", tint = c.fgDim)
            }
        }

        ConduitCard(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(logs.asReversed(), key = { it.id }) { entry ->
                    val levelColor = when (entry.level) {
                        "ERROR" -> c.err
                        "WARN" -> c.warn
                        else -> c.flow
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = entry.timestamp,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = c.fgFaint
                        )
                        Text(
                            text = entry.level,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = levelColor
                        )
                        Text(
                            text = entry.message,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = c.fg
                        )
                    }
                }
            }
        }
    }
}
