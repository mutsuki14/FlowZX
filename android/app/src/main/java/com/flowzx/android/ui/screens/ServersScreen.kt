package com.flowzx.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.model.PreferredCore
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.SignalBars
import com.flowzx.android.ui.components.detectRegionBadge
import com.flowzx.android.ui.theme.LocalConduitColors
import kotlinx.coroutines.launch

@Composable
fun ServersScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val servers by repository.servers.collectAsState()
    val subscriptions by repository.subscriptions.collectAsState()
    val selectedId by repository.selectedServerId.collectAsState()

    var showAddSubDialog by remember { mutableStateOf(false) }
    var showImportUriDialog by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("节点与订阅", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${subscriptions.size} 个订阅 · ${servers.size} 个节点", fontSize = 12.sp, color = c.fgFaint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = {
                        if (!isTesting && servers.isNotEmpty()) {
                            isTesting = true
                            scope.launch {
                                repository.testAllLatencies()
                                isTesting = false
                            }
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Speed, contentDescription = "测速", tint = c.flow)
                }
                IconButton(onClick = { showImportUriDialog = true }) {
                    Icon(Icons.Rounded.Link, contentDescription = "导入链接", tint = c.fgDim)
                }
                Button(
                    onClick = { showAddSubDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("订阅", fontSize = 12.sp)
                }
            }
        }

        // Subscriptions strip
        if (subscriptions.isNotEmpty()) {
            ConduitCard {
                Text("已添加订阅", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                subscriptions.forEach { sub ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = sub.name,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ConduitPill(
                                    text = "优先 ${sub.preferredCore.label}",
                                    bgColor = c.flowWeak,
                                    fgColor = c.flowHi
                                )
                                Text("${sub.nodeCount} 节点", fontSize = 11.sp, color = c.fgFaint)
                            }
                        }
                        IconButton(onClick = { repository.deleteSubscription(sub.id) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "删除订阅",
                                tint = c.err,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Nodes list
        if (servers.isEmpty()) {
            ConduitCard {
                Text("暂无节点", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                Text(
                    "点击右上角「+ 订阅」添加订阅链接（支持选择优先 sing-box 或 Xray 内核），或点击链接图标导入单条分享链。",
                    fontSize = 12.sp,
                    color = c.fgFaint
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(servers, key = { it.id }) { node ->
                    val isSelected = node.id == selectedId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                repository.selectServer(node.id)
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) c.flowWeak.copy(alpha = 0.55f) else c.surface,
                        border = BorderStroke(1.dp, if (isSelected) c.flow else c.line)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 3dp Conduit Teal Accent Bar for selected node
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .background(if (isSelected) c.flow else Color.Transparent)
                            )
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = node.name,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) c.flowHi else c.fg,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        detectRegionBadge(node.name)?.let { region ->
                                            ConduitPill(region, c.surface3, c.fg)
                                        }
                                        ConduitPill(
                                            text = node.protocol.uppercase(),
                                            bgColor = c.flowWeak,
                                            fgColor = c.flowHi
                                        )
                                        ConduitPill(
                                            text = node.effectiveCore().label,
                                            bgColor = c.surface3,
                                            fgColor = c.fgDim
                                        )
                                        node.latencyMs?.let { ms ->
                                            SignalBars(ms)
                                            Text(
                                                text = "${ms}ms",
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = if (ms < 120) c.ok else if (ms < 250) c.warn else c.err
                                            )
                                        }
                                    }
                                }
                                IconButton(onClick = { repository.deleteServer(node.id) }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除节点",
                                        tint = c.fgFaint,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSubDialog) {
        AddSubscriptionDialog(
            onDismiss = { showAddSubDialog = false },
            onConfirm = { name, url, preferredCore, ua ->
                scope.launch {
                    repository.addSubscription(name, url, preferredCore, ua)
                    showAddSubDialog = false
                }
            }
        )
    }

    if (showImportUriDialog) {
        var uriText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportUriDialog = false },
            title = { Text("导入分享链接") },
            text = {
                OutlinedTextField(
                    value = uriText,
                    onValueChange = { uriText = it },
                    label = { Text("vless:// / vmess:// / trojan:// / ss:// / hy2://") },
                    singleLine = false,
                    maxLines = 4
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (uriText.isNotBlank()) {
                        repository.importShareUri(uriText)
                        showImportUriDialog = false
                    }
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showImportUriDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun AddSubscriptionDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, PreferredCore, String) -> Unit
) {
    val c = LocalConduitColors.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var preferredCore by remember { mutableStateOf(PreferredCore.SING_BOX) }
    var userAgent by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text("添加订阅", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("订阅名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("订阅地址 (URL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("优先内核", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                    ConduitSegmentedControl(
                        items = PreferredCore.entries,
                        selected = preferredCore,
                        labelOf = {
                            if (it == PreferredCore.SING_BOX) "sing-box（默认）" else "Xray"
                        },
                        onSelect = { preferredCore = it }
                    )
                    Text(
                        "不兼容 Xray 的协议将自动回落到 sing-box。",
                        fontSize = 11.sp,
                        color = c.fgFaint
                    )
                }
                OutlinedTextField(
                    value = userAgent,
                    onValueChange = { userAgent = it },
                    label = { Text("自定义 User-Agent（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                enabled = !loading && name.isNotBlank() && url.isNotBlank(),
                onClick = {
                    loading = true
                    onConfirm(name, url, preferredCore, userAgent)
                }
            ) {
                Text(if (loading) "拉取中..." else "添加并更新")
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !loading, onClick = onDismiss) { Text("取消") }
        }
    )
}
