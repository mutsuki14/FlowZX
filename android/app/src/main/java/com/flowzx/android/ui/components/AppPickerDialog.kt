package com.flowzx.android.ui.components

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.ui.theme.LocalConduitColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val label: String, val packageName: String, val system: Boolean)

private suspend fun loadInstalledApps(context: Context): List<InstalledApp> = withContext(Dispatchers.IO) {
    val pm = context.packageManager
    pm.getInstalledApplications(0)
        .filter { it.packageName != context.packageName }
        .map {
            InstalledApp(
                pm.getApplicationLabel(it).toString(),
                it.packageName,
                (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            )
        }
        .sortedBy { it.label.lowercase() }
}

/**
 * 应用选择器。[selected] 为 null 时是单选（点中即回调 [onPick]），否则为多选（确定后回调 [onConfirm]）。
 */
@Composable
fun AppPickerDialog(
    title: String,
    onDismiss: () -> Unit,
    selected: Set<String>? = null,
    onPick: (InstalledApp) -> Unit = {},
    onConfirm: (Set<String>) -> Unit = {}
) {
    val c = LocalConduitColors.current
    val context = LocalContext.current
    val apps by produceState<List<InstalledApp>?>(null) { value = loadInstalledApps(context) }
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(selected.orEmpty()) }

    val visible = remember(apps, query, showSystem) {
        val q = query.trim()
        apps.orEmpty()
            // 已选中的系统应用始终显示，否则用户无法取消
            .filter { showSystem || !it.system || it.packageName in selected.orEmpty() }
            .filter { q.isEmpty() || it.label.contains(q, true) || it.packageName.contains(q, true) }
            .sortedByDescending { it.packageName in selected.orEmpty() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(str(R.string.search_apps), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showSystem = !showSystem },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = showSystem, onCheckedChange = { showSystem = it })
                    Text(str(R.string.show_system_apps), fontSize = 12.sp, color = c.fgDim)
                }
                if (apps == null) Text(str(R.string.loading_apps), fontSize = 12.sp, color = c.fgFaint)
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(visible, key = { it.packageName }) { app ->
                        val toggle = {
                            checked = if (app.packageName in checked) checked - app.packageName else checked + app.packageName
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { if (selected == null) onPick(app) else toggle() }
                                .padding(vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected != null) {
                                Checkbox(checked = app.packageName in checked, onCheckedChange = { toggle() })
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.fg)
                                Text(app.packageName, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgFaint)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (selected != null) Button(onClick = { onConfirm(checked) }) { Text(str(R.string.confirm_count, checked.size)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) } }
    )
}
