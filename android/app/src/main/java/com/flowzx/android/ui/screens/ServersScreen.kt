package com.flowzx.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.ImportPayload
import com.flowzx.android.data.QrImage
import com.flowzx.android.data.RegionDetector
import com.flowzx.android.data.ShareUri
import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitChip
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.ConfirmDialog
import com.flowzx.android.ui.components.SignalBars
import com.flowzx.android.ui.components.formatBytes
import com.flowzx.android.ui.theme.LocalConduitColors
import com.flowzx.android.vpn.OutboundBuilder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

private class IndexedNode(val node: ServerNode) {
    val name = node.name.lowercase()
    val protocol = node.protocol.lowercase()
    val address = node.address.lowercase()
    val region = RegionDetector.badge(node.name)
}

private enum class NodeSortMode(val label: String) {
    DEFAULT("默认"),
    LATENCY("延迟升序"),
    NAME("名称 A-Z"),
    PROTOCOL("协议")
}

@Composable
fun ServersScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val haptics = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val servers by repository.servers.collectAsState()
    val subscriptions by repository.subscriptions.collectAsState()
    val selectedId by repository.selectedServerId.collectAsState()

    var selectedGroup by remember { mutableStateOf("ALL") } // ALL | MANUAL | sub.id
    var searchQuery by remember { mutableStateOf("") }
    var selectedRegion by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(NodeSortMode.DEFAULT) }
    var isGridMode by remember { mutableStateOf(false) }

    var showAddSubDialog by remember { mutableStateOf(false) }
    var editingSub by remember { mutableStateOf<SubscriptionItem?>(null) }
    var showImportUriDialog by remember { mutableStateOf(false) }
    var actionNode by remember { mutableStateOf<ServerNode?>(null) }
    var renameNode by remember { mutableStateOf<ServerNode?>(null) }

    var isTesting by remember { mutableStateOf(false) }
    var pingDone by remember { mutableIntStateOf(0) }
    var pingTotal by remember { mutableIntStateOf(0) }
    var isRefreshingSub by remember { mutableStateOf(false) }
    var subError by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    var confirmDeleteSub by remember { mutableStateOf<SubscriptionItem?>(null) }

    val testAll: (after: () -> Unit) -> Unit = { after ->
        if (!isTesting && servers.isNotEmpty()) {
            isTesting = true
            pingDone = 0
            pingTotal = servers.size
            scope.launch {
                repository.testAllLatencies { done, total ->
                    pingDone = done
                    pingTotal = total
                }
                isTesting = false
                after()
            }
        }
    }
    val pickFastest = {
        val node = repository.selectFastestServer()
        repository.notify(if (node != null) "已选择 ${node.name}（${node.latencyMs}ms）" else "没有测速成功的节点")
    }

    var importText by remember { mutableStateOf<String?>(null) }
    var subDraft by remember { mutableStateOf<ImportPayload.Subscription?>(null) }
    val pendingImport by repository.pendingImport.collectAsState()
    LaunchedEffect(pendingImport) {
        when (val p = pendingImport) {
            is ImportPayload.Subscription -> { showImportUriDialog = false; subDraft = p; showAddSubDialog = true }
            is ImportPayload.Nodes -> { showAddSubDialog = false; importText = p.links; showImportUriDialog = true }
            null -> return@LaunchedEffect
        }
        repository.consumeImport()
    }
    val context = LocalContext.current
    val scanner = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let(repository::requestImport) }
    val scan = {
        scanner.launch(
            ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("对准订阅或节点的二维码")
                .setBeepEnabled(false).setOrientationLocked(false)
        )
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val text = QrImage.decode(context, uri)
            if (text != null) repository.requestImport(text) else repository.notify("图片中没有识别到二维码")
        }
    }

    val groupFiltered = remember(servers, selectedGroup) {
        when (selectedGroup) {
            "ALL" -> servers
            "MANUAL" -> servers.filter { it.subscriptionId == null }
            else -> servers.filter { it.subscriptionId == selectedGroup }
        }
    }

    val indexed = remember(groupFiltered) { groupFiltered.map(::IndexedNode) }
    val availableRegions = remember(indexed) {
        indexed.mapNotNull { it.region }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
    }
    val displayNodes = remember(indexed, searchQuery, selectedRegion, sortMode) {
        val q = searchQuery.trim().lowercase()
        val filtered = indexed.filterTo(ArrayList()) {
            (selectedRegion == null || it.region == selectedRegion) &&
                (q.isEmpty() || q in it.name || q in it.protocol || q in it.address)
        }
        val pinned = compareByDescending<IndexedNode> { it.node.pinned }
        filtered.sortWith(when (sortMode) {
            NodeSortMode.DEFAULT -> pinned
            NodeSortMode.LATENCY -> pinned.thenBy {
                when (val ms = it.node.latencyMs) {
                    null -> Int.MAX_VALUE - 1
                    ServerNode.LATENCY_FAILED -> Int.MAX_VALUE
                    else -> ms
                }
            }
            NodeSortMode.NAME -> pinned.thenBy { it.name }
            NodeSortMode.PROTOCOL -> pinned.thenBy { it.protocol }
        })
        filtered.map { it.node }
    }

    val activeSub = remember(subscriptions, selectedGroup) {
        subscriptions.find { it.id == selectedGroup }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top Header + Action Toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("节点与订阅", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${subscriptions.size} 个订阅 · ${servers.size} 个节点", fontSize = 12.sp, color = c.fgFaint)
            }
            Button(
                onClick = { showAddSubDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("订阅", fontSize = 13.sp)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton("更新", Icons.Rounded.Refresh, c.fgDim, Modifier.weight(1f), {
                        if (!isRefreshingSub && subscriptions.isNotEmpty()) {
                            isRefreshingSub = true
                            scope.launch {
                                val failed = repository.refreshAllSubscriptions()
                                subError = if (failed.isEmpty()) null
                                else "更新失败，已保留原有节点：${failed.joinToString("、")}（原因见日志）"
                                if (failed.isEmpty()) repository.notify("订阅已全部更新")
                                isRefreshingSub = false
                            }
                        }
                    })
            ToolButton("测速", Icons.Rounded.Speed, c.flow, Modifier.weight(1f), {
                        testAll {
                            val ok = repository.servers.value.count { (it.latencyMs ?: 0) > 0 }
                            repository.notify("测速完成：$ok 个可用")
                        }
                    })
            ToolButton("选最快", Icons.Rounded.Bolt, c.ok, Modifier.weight(1f), {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        when {
                            servers.isEmpty() -> repository.notify("还没有节点，请先添加订阅或导入链接")
                            servers.any { (it.latencyMs ?: 0) > 0 } -> pickFastest()
                            else -> {
                                repository.notify("正在测速，完成后自动选择最快节点")
                                testAll { pickFastest() }
                            }
                        }
                    })
            ToolButton("扫码", Icons.Rounded.QrCodeScanner, c.fgDim, Modifier.weight(1f), { scan() })
            ToolButton("导入", Icons.Rounded.Link, c.fgDim, Modifier.weight(1f), { showImportUriDialog = true })
        }

        // Concurrent Ping Progress Bar
        if (isTesting && pingTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "并发测速中 $pingDone / $pingTotal ...",
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = c.flowHi
                )
                LinearProgressIndicator(
                    progress = { pingDone.toFloat() / pingTotal.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = c.flow,
                    trackColor = c.surface2
                )
            }
        }

        subError?.let { msg ->
            Text(
                text = "$msg（点按关闭）",
                fontSize = 12.sp,
                color = c.err,
                modifier = Modifier.fillMaxWidth().clickable { subError = null }
            )
        }

        // Subscription Group Tabs
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GroupChip("全部 (${servers.size})", selectedGroup == "ALL") {
                selectedGroup = "ALL"; selectedRegion = null
            }
            val manualCount = servers.count { it.subscriptionId == null }
            if (manualCount > 0) {
                GroupChip("手动 ($manualCount)", selectedGroup == "MANUAL") {
                    selectedGroup = "MANUAL"; selectedRegion = null
                }
            }
            subscriptions.forEach { sub ->
                GroupChip("${sub.name} (${sub.nodeCount})", selectedGroup == sub.id) {
                    selectedGroup = sub.id; selectedRegion = null
                }
            }
        }

        // Active Subscription Info Card (Traffic / Expire / Refresh / Edit / Delete)
        if (activeSub != null) {
            ConduitCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(activeSub.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = c.fg)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${activeSub.nodeCount} 节点", fontSize = 12.sp, color = c.fgFaint)
                        }
                    }
                    Row {
                        IconButton(onClick = {
                            if (!isRefreshingSub) {
                                isRefreshingSub = true
                                scope.launch {
                                    subError = repository.refreshSubscription(activeSub.id).exceptionOrNull()
                                        ?.let { "「${activeSub.name}」更新失败，已保留原有节点：${it.message}" }
                                    if (subError == null) repository.notify("「${activeSub.name}」已更新")
                                    isRefreshingSub = false
                                }
                            }
                        }) { Icon(Icons.Rounded.Refresh, "刷新订阅", tint = c.flow, modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { editingSub = activeSub }) {
                            Icon(Icons.Rounded.Edit, "编辑订阅", tint = c.fgDim, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            confirmDeleteSub = activeSub
                        }) { Icon(Icons.Rounded.DeleteOutline, "删除订阅", tint = c.err, modifier = Modifier.size(18.dp)) }
                    }
                }
                activeSub.userInfo?.let { info ->
                    val used = info.upload + info.download
                    if (info.total > 0L) {
                        val ratio = (used.toFloat() / info.total.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("已用 ${formatBytes(used)} / ${formatBytes(info.total)}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgDim)
                                if (info.expire > 0L) {
                                    val days = ((info.expire * 1000L - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0L)
                                    Text("剩余 ${days} 天", fontSize = 12.sp, color = if (days <= 7) c.warn else c.ok)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                color = if (ratio > 0.85f) c.warn else c.flow,
                                trackColor = c.surface2
                            )
                        }
                    }
                }
            }
        }

        // Search + View Mode + Clear Unreachable
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索节点、协议或地址...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(17.dp)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { isGridMode = !isGridMode }) {
                Icon(
                    if (isGridMode) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    contentDescription = "切换视图",
                    tint = c.fgDim
                )
            }
            IconButton(onClick = { confirmClear = true }) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = "清理失效节点", tint = c.fgDim)
            }
        }

        // Sort Selector
        ConduitSegmentedControl(
            items = NodeSortMode.entries,
            selected = sortMode,
            labelOf = { it.label },
            onSelect = { sortMode = it }
        )

        // Region Filter Chips
        if (availableRegions.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                GroupChip("全部地区", selectedRegion == null) { selectedRegion = null }
                availableRegions.forEach { (region, count) ->
                    GroupChip("$region ($count)", selectedRegion == region) {
                        selectedRegion = if (selectedRegion == region) null else region
                    }
                }
            }
        }

        // Nodes List or 2-Column Grid
        if (displayNodes.isEmpty()) {
            ConduitCard {
                Text("暂无匹配节点", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                Text(
                    "点击右上角「+ 订阅」添加订阅链接（支持 Clash YAML 与 Base64），或点击链接图标从剪贴板批量导入。",
                    fontSize = 12.sp,
                    color = c.fgFaint
                )
            }
        } else if (isGridMode) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(displayNodes, key = { it.id }) { node ->
                    NodeCardItem(
                        node = node,
                        isSelected = node.id == selectedId,
                        compact = true,
                        onSelect = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            repository.selectServer(node.id)
                        },
                        onMore = { actionNode = node }
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(displayNodes, key = { it.id }) { node ->
                    NodeCardItem(
                        node = node,
                        isSelected = node.id == selectedId,
                        compact = false,
                        onSelect = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            repository.selectServer(node.id)
                        },
                        onMore = { actionNode = node }
                    )
                }
            }
        }
    }

    // Add Subscription Dialog
    if (showAddSubDialog) {
        key(subDraft) {
            SubscriptionEditorDialog(
                initial = null,
                draft = subDraft,
                onDismiss = { showAddSubDialog = false; subDraft = null },
                onConfirm = { name, url, ua ->
                    repository.addSubscription(name, url, ua).map { count ->
                        showAddSubDialog = false
                        subDraft = null
                        repository.notify("已添加「$name」，共 $count 个节点")
                    }
                }
            )
        }
    }

    // Edit Subscription Dialog
    editingSub?.let { sub ->
        SubscriptionEditorDialog(
            initial = sub,
            onDismiss = { editingSub = null },
            onConfirm = { name, url, ua ->
                repository.updateSubscription(sub.id, name, url, ua)
                editingSub = null
                Result.success(Unit)
            }
        )
    }

    confirmDeleteSub?.let { sub ->
        ConfirmDialog(
            title = "删除订阅",
            text = "将删除「${sub.name}」及其 ${servers.count { it.subscriptionId == sub.id }} 个节点，此操作不能撤销。",
            confirmLabel = "删除",
            onDismiss = { confirmDeleteSub = null },
            onConfirm = {
                repository.deleteSubscription(sub.id)
                selectedGroup = "ALL"
                confirmDeleteSub = null
            }
        )
    }

    // Clear Failed Nodes Confirmation
    if (confirmClear) {
        val failed = servers.count { it.latencyMs == ServerNode.LATENCY_FAILED }
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("清理失效节点", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (failed == 0) "没有测速失败的节点。请先测速，未测速的节点不会被清理。"
                    else "将删除全部分组中测速失败的 $failed 个节点，未测速的节点会保留。若当前网络异常，建议重新测速后再清理。"
                )
            },
            confirmButton = {
                if (failed > 0) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = c.err, contentColor = Color.White),
                        onClick = {
                            repository.clearUnreachableServers()
                            confirmClear = false
                        }
                    ) { Text("删除 $failed 个") }
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(if (failed > 0) "取消" else "知道了") }
            }
        )
    }

    // Batch URI Import Dialog (Auto-detects Clipboard!)
    if (showImportUriDialog) {
        val clipText = remember { clipboard.getText()?.text ?: "" }
        var uriText by remember(importText) {
            mutableStateOf(importText ?: if (clipText.contains("://")) clipText else "")
        }
        var importError by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImportUriDialog = false; importText = null },
            title = { Text("批量导入分享链接", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("支持多行粘贴 vless:// / vmess:// / trojan:// / ss:// / hy2:// / tuic://", fontSize = 12.sp, color = c.fgFaint)
                    OutlinedTextField(
                        value = uriText,
                        onValueChange = { uriText = it; importError = null },
                        isError = importError != null,
                        supportingText = importError?.let { { Text(it) } },
                        label = { Text("分享链接（每行一条）") },
                        singleLine = false,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { showImportUriDialog = false; importText = null; imagePicker.launch("image/*") }) {
                        Text("从相册图片识别二维码")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val count = repository.importBatchUris(uriText)
                    if (count > 0) {
                        showImportUriDialog = false
                        importText = null
                        repository.notify("已导入 $count 个节点")
                    } else if (ImportPayload.parse(uriText) is ImportPayload.Subscription) {
                        repository.requestImport(uriText) // 粘贴的是订阅地址，转到添加订阅
                    } else {
                        importError = "没有识别到节点链接，请检查内容"
                    }
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showImportUriDialog = false; importText = null }) { Text("取消") }
            }
        )
    }

    // Node Action Menu Dialog
    actionNode?.let { node ->
        AlertDialog(
            onDismissRequest = { actionNode = null },
            title = { Text(node.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutboundBuilder.problem(node)?.let { Text(it, fontSize = 12.sp, color = c.warn) }
                    ActionRow("单节点测速", Icons.Rounded.Speed) {
                        scope.launch { repository.testSingleLatency(node.id) }
                        actionNode = null
                    }
                    ActionRow(if (node.pinned) "取消置顶收藏" else "置顶收藏 ⭐", Icons.Rounded.PushPin) {
                        repository.togglePinServer(node.id)
                        actionNode = null
                    }
                    if (node.rawUri.isNotBlank()) {
                        ActionRow("复制分享链接", Icons.Rounded.ContentCopy) {
                            clipboard.setText(AnnotatedString(node.rawUri))
                            repository.notify("已复制分享链接")
                            actionNode = null
                        }
                    }
                    ActionRow("重命名节点", Icons.Rounded.Edit) {
                        renameNode = node
                        actionNode = null
                    }
                    ActionRow("删除节点", Icons.Rounded.DeleteOutline, tint = c.err) {
                        repository.deleteServer(node.id)
                        actionNode = null
                    }
                }
            },
            confirmButton = { TextButton(onClick = { actionNode = null }) { Text("关闭") } }
        )
    }

    // Rename Node Dialog
    renameNode?.let { node ->
        var newName by remember { mutableStateOf(node.name) }
        AlertDialog(
            onDismissRequest = { renameNode = null },
            title = { Text("重命名节点", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("节点名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    repository.renameServer(node.id, newName)
                    renameNode = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renameNode = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun GroupChip(label: String, selected: Boolean, onClick: () -> Unit) = ConduitChip(label, selected, onClick = onClick)

/** 图标 + 文字的工具按钮，整块可点。 */
@Composable
private fun ToolButton(label: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val c = LocalConduitColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button) { onClick() }
            .heightIn(min = 52.dp)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 12.sp, color = c.fgDim, maxLines = 1)
    }
}

@Composable
private fun ActionRow(
    label: String,
    icon: ImageVector,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val c = LocalConduitColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint ?: c.fgDim, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 14.sp, color = tint ?: c.fg)
    }
}

@Composable
private fun NodeCardItem(
    node: ServerNode,
    isSelected: Boolean,
    compact: Boolean,
    onSelect: () -> Unit,
    onMore: () -> Unit
) {
    val c = LocalConduitColors.current
    val unsupported = remember(node.rawUri, node.protocol) { OutboundBuilder.problem(node) != null }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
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
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(if (isSelected) c.flow else Color.Transparent)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(if (compact) 9.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (node.pinned) "⭐ ${node.name}" else node.name,
                        fontSize = if (compact) 12.sp else 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) c.flowHi else c.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RegionDetector.badge(node.name)?.let { region ->
                            ConduitPill(region, c.surface3, c.fg)
                        }
                        if (!compact) {
                            ConduitPill(node.protocol.uppercase(), c.flowWeak, c.flowHi)
                        }
                        if (unsupported) ConduitPill("不支持", c.warnWeak, c.warn)
                        else if (node.latencyMs == ServerNode.LATENCY_FAILED) Text("失败", fontSize = 12.sp, color = c.err)
                        else node.latencyMs?.let { ms ->
                            SignalBars(ms)
                            Text(
                                text = "${ms}ms",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (ms < 120) c.ok else if (ms < 250) c.warn else c.err
                            )
                        }
                    }
                }
                IconButton(onClick = onMore) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "更多操作", tint = c.fgFaint, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun SubscriptionEditorDialog(
    initial: SubscriptionItem?,
    draft: ImportPayload.Subscription? = null,
    onDismiss: () -> Unit,
    onConfirm: suspend (String, String, String) -> Result<Unit>
) {
    val c = LocalConduitColors.current
    var name by remember { mutableStateOf(initial?.name ?: draft?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: draft?.url ?: "") }
    var userAgent by remember { mutableStateOf(initial?.userAgent ?: "") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(if (initial == null) "添加订阅" else "编辑订阅", fontWeight = FontWeight.Bold) },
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
                OutlinedTextField(
                    value = userAgent,
                    onValueChange = { userAgent = it },
                    label = { Text("自定义 User-Agent（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let { Text(it, fontSize = 12.sp, color = c.err) }
            }
        },
        confirmButton = {
            Button(
                enabled = !loading && name.isNotBlank() && url.isNotBlank(),
                onClick = {
                    if (!ShareUri.isHttpUrl(url)) {
                        error = "订阅地址必须以 http:// 或 https:// 开头"
                        return@Button
                    }
                    loading = true
                    error = null
                    scope.launch {
                        onConfirm(name, url, userAgent).onFailure { error = "添加失败：${it.message}" }
                        loading = false
                    }
                }
            ) {
                Text(if (loading) "处理中..." else if (initial == null) "添加并更新" else "保存修改")
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !loading, onClick = onDismiss) { Text("取消") }
        }
    )
}
