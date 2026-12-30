package com.flowzx.android.ui.screens

import androidx.annotation.StringRes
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.rounded.QrCode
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
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.ImportPayload
import com.flowzx.android.data.QrImage
import com.flowzx.android.data.RegionDetector
import com.flowzx.android.data.ShareUri
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitChip
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.ConfirmDialog
import com.flowzx.android.ui.components.QrDialog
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

private enum class NodeSortMode(@StringRes private val labelRes: Int) {
    DEFAULT(R.string.sort_default),
    LATENCY(R.string.sort_latency),
    NAME(R.string.sort_name),
    PROTOCOL(R.string.sort_protocol);

    val label: String get() = str(labelRes)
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
    var qr by remember { mutableStateOf<Pair<String, String>?>(null) } // 标题 to 内容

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
        repository.notify(if (node != null) str(R.string.node_selected, node.name, node.latencyMs) else str(R.string.no_tested_node))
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
            ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(str(R.string.scan_prompt))
                .setBeepEnabled(false).setOrientationLocked(false)
        )
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val text = QrImage.decode(context, uri)
            if (text != null) repository.requestImport(text) else repository.notify(str(R.string.image_no_qr))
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
                Text(str(R.string.nodes_title), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text(str(R.string.nodes_summary, subscriptions.size, servers.size), fontSize = 12.sp, color = c.fgFaint)
            }
            Button(
                onClick = { showAddSubDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(str(R.string.subscription), fontSize = 13.sp)
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToolButton(str(R.string.update), Icons.Rounded.Refresh, c.fgDim, Modifier.weight(1f), {
                        if (!isRefreshingSub && subscriptions.isNotEmpty()) {
                            isRefreshingSub = true
                            scope.launch {
                                val failed = repository.refreshAllSubscriptions()
                                subError = if (failed.isEmpty()) null
                                else str(R.string.subs_update_failed, failed.joinToString())
                                if (failed.isEmpty()) repository.notify(str(R.string.subs_updated))
                                isRefreshingSub = false
                            }
                        }
                    })
            ToolButton(str(R.string.speed_test), Icons.Rounded.Speed, c.flow, Modifier.weight(1f), {
                        testAll {
                            val ok = repository.servers.value.count { (it.latencyMs ?: 0) > 0 }
                            repository.notify(str(R.string.test_done, ok))
                        }
                    })
            ToolButton(str(R.string.pick_fastest), Icons.Rounded.Bolt, c.ok, Modifier.weight(1f), {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        when {
                            servers.isEmpty() -> repository.notify(str(R.string.no_nodes_yet))
                            servers.any { (it.latencyMs ?: 0) > 0 } -> pickFastest()
                            else -> {
                                repository.notify(str(R.string.testing_then_pick))
                                testAll { pickFastest() }
                            }
                        }
                    })
            ToolButton(str(R.string.scan), Icons.Rounded.QrCodeScanner, c.fgDim, Modifier.weight(1f), { scan() })
            ToolButton(str(R.string.import_action), Icons.Rounded.Link, c.fgDim, Modifier.weight(1f), { showImportUriDialog = true })
        }

        // Concurrent Ping Progress Bar
        if (isTesting && pingTotal > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = str(R.string.testing_progress, pingDone, pingTotal),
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
                text = str(R.string.tap_to_dismiss, msg),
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
            GroupChip(str(R.string.group_all, servers.size), selectedGroup == "ALL") {
                selectedGroup = "ALL"; selectedRegion = null
            }
            val manualCount = servers.count { it.subscriptionId == null }
            if (manualCount > 0) {
                GroupChip(str(R.string.group_manual, manualCount), selectedGroup == "MANUAL") {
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
                            Text(str(R.string.node_count, activeSub.nodeCount), fontSize = 12.sp, color = c.fgFaint)
                        }
                    }
                    Row {
                        IconButton(onClick = {
                            if (!isRefreshingSub) {
                                isRefreshingSub = true
                                scope.launch {
                                    subError = repository.refreshSubscription(activeSub.id).exceptionOrNull()
                                        ?.let { str(R.string.sub_update_failed, activeSub.name, it.message) }
                                    if (subError == null) repository.notify(str(R.string.sub_updated, activeSub.name))
                                    isRefreshingSub = false
                                }
                            }
                        }) { Icon(Icons.Rounded.Refresh, str(R.string.sub_refresh), tint = c.flow, modifier = Modifier.size(18.dp)) }
                        IconButton(onClick = { qr = activeSub.name to ImportPayload.shareLink(activeSub.name, activeSub.url) }) {
                            Icon(Icons.Rounded.QrCode, str(R.string.show_qr), tint = c.fgDim, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { editingSub = activeSub }) {
                            Icon(Icons.Rounded.Edit, str(R.string.sub_edit), tint = c.fgDim, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            confirmDeleteSub = activeSub
                        }) { Icon(Icons.Rounded.DeleteOutline, str(R.string.sub_delete), tint = c.err, modifier = Modifier.size(18.dp)) }
                    }
                }
                activeSub.userInfo?.let { info ->
                    val used = info.upload + info.download
                    if (info.total > 0L) {
                        val ratio = (used.toFloat() / info.total.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(str(R.string.sub_used, formatBytes(used), formatBytes(info.total)), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgDim)
                                if (info.expire > 0L) {
                                    val days = ((info.expire * 1000L - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0L)
                                    Text(str(R.string.sub_days_left, days), fontSize = 12.sp, color = if (days <= 7) c.warn else c.ok)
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
                placeholder = { Text(str(R.string.search_nodes), fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, modifier = Modifier.size(17.dp)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { isGridMode = !isGridMode }) {
                Icon(
                    if (isGridMode) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    contentDescription = str(R.string.toggle_view),
                    tint = c.fgDim
                )
            }
            IconButton(onClick = { confirmClear = true }) {
                Icon(Icons.Rounded.CleaningServices, contentDescription = str(R.string.clear_failed), tint = c.fgDim)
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
                GroupChip(str(R.string.all_regions), selectedRegion == null) { selectedRegion = null }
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
                Text(str(R.string.no_matching_nodes), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                Text(
                    str(R.string.nodes_empty_hint),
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
                onConfirm = { name, url, ua, include, exclude ->
                    repository.saveSubscription(null, name, url, ua, include, exclude).map { count ->
                        showAddSubDialog = false
                        subDraft = null
                        repository.notify(str(R.string.sub_added, name, count))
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
            onConfirm = { name, url, ua, include, exclude ->
                repository.saveSubscription(sub, name, url, ua, include, exclude).map {
                    editingSub = null
                    subError = null
                    repository.notify(str(R.string.sub_updated, name))
                }
            }
        )
    }

    qr?.let { (title, content) -> QrDialog(title, content) { qr = null } }

    confirmDeleteSub?.let { sub ->
        ConfirmDialog(
            title = str(R.string.sub_delete),
            text = str(R.string.sub_delete_confirm, sub.name, servers.count { it.subscriptionId == sub.id }),
            confirmLabel = str(R.string.delete),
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
            title = { Text(str(R.string.clear_failed), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (failed == 0) str(R.string.clear_failed_none)
                    else str(R.string.clear_failed_confirm, failed)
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
                    ) { Text(str(R.string.delete_count, failed)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(if (failed > 0) str(R.string.cancel) else str(R.string.got_it)) }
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
            title = { Text(str(R.string.import_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(str(R.string.import_formats), fontSize = 12.sp, color = c.fgFaint)
                    OutlinedTextField(
                        value = uriText,
                        onValueChange = { uriText = it; importError = null },
                        isError = importError != null,
                        supportingText = importError?.let { { Text(it) } },
                        label = { Text(str(R.string.import_label)) },
                        singleLine = false,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { showImportUriDialog = false; importText = null; imagePicker.launch("image/*") }) {
                        Text(str(R.string.qr_from_gallery))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val count = repository.importBatchUris(uriText)
                    if (count > 0) {
                        showImportUriDialog = false
                        importText = null
                        repository.notify(str(R.string.nodes_imported_count, count))
                    } else if (ImportPayload.parse(uriText) is ImportPayload.Subscription) {
                        repository.requestImport(uriText) // 粘贴的是订阅地址，转到添加订阅
                    } else {
                        importError = str(R.string.import_no_links)
                    }
                }) { Text(str(R.string.import_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showImportUriDialog = false; importText = null }) { Text(str(R.string.cancel)) }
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
                    val problem = OutboundBuilder.problem(node)
                        ?: if (OutboundBuilder.ignoresInsecure(node)) str(R.string.insecure_note) else null
                    problem?.let { Text(it, fontSize = 12.sp, color = c.warn) }
                    ActionRow(str(R.string.test_node), Icons.Rounded.Speed) {
                        scope.launch { repository.testSingleLatency(node.id) }
                        actionNode = null
                    }
                    ActionRow(if (node.pinned) str(R.string.unpin) else str(R.string.pin), Icons.Rounded.PushPin) {
                        repository.togglePinServer(node.id)
                        actionNode = null
                    }
                    // 从 Clash 订阅得到的不支持节点没有保存凭据，链接不可用
                    if (node.protocol == "vmess" || ShareUri.parse(node.rawUri)?.userInfo?.isNotEmpty() == true) {
                        ActionRow(str(R.string.show_qr), Icons.Rounded.QrCode) {
                            qr = node.name to node.rawUri
                            actionNode = null
                        }
                        ActionRow(str(R.string.copy_link), Icons.Rounded.ContentCopy) {
                            clipboard.setText(AnnotatedString(node.rawUri))
                            repository.notify(str(R.string.link_copied))
                            actionNode = null
                        }
                    }
                    ActionRow(str(R.string.node_rename), Icons.Rounded.Edit) {
                        renameNode = node
                        actionNode = null
                    }
                    ActionRow(str(R.string.node_delete), Icons.Rounded.DeleteOutline, tint = c.err) {
                        repository.deleteServer(node.id)
                        actionNode = null
                    }
                }
            },
            confirmButton = { TextButton(onClick = { actionNode = null }) { Text(str(R.string.close)) } }
        )
    }

    // Rename Node Dialog
    renameNode?.let { node ->
        var newName by remember { mutableStateOf(node.name) }
        AlertDialog(
            onDismissRequest = { renameNode = null },
            title = { Text(str(R.string.node_rename), fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(str(R.string.node_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    repository.renameServer(node.id, newName)
                    renameNode = null
                }) { Text(str(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renameNode = null }) { Text(str(R.string.cancel)) } }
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
                        if (unsupported) ConduitPill(str(R.string.unsupported), c.warnWeak, c.warn)
                        else if (node.latencyMs == ServerNode.LATENCY_FAILED) Text(str(R.string.failed), fontSize = 12.sp, color = c.err)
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
                    Icon(Icons.Rounded.MoreVert, contentDescription = str(R.string.more_actions), tint = c.fgFaint, modifier = Modifier.size(20.dp))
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
    onConfirm: suspend (name: String, url: String, userAgent: String, include: String, exclude: String) -> Result<Unit>
) {
    val c = LocalConduitColors.current
    var name by remember { mutableStateOf(initial?.name ?: draft?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: draft?.url ?: "") }
    var userAgent by remember { mutableStateOf(initial?.userAgent ?: "") }
    var include by remember { mutableStateOf(initial?.include ?: "") }
    var exclude by remember { mutableStateOf(initial?.exclude ?: "") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (initial == null) str(R.string.sub_add) else str(R.string.sub_edit), fontWeight = FontWeight.Bold)
                error?.let { Text(it, fontSize = 12.sp, lineHeight = 16.sp, color = c.err) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(str(R.string.sub_name)) },
                    enabled = !loading,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(str(R.string.sub_url)) },
                    enabled = !loading,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = userAgent,
                    onValueChange = { userAgent = it },
                    label = { Text(str(R.string.sub_ua)) },
                    enabled = !loading,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = exclude,
                    onValueChange = { exclude = it },
                    label = { Text(str(R.string.sub_exclude)) },
                    enabled = !loading,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = include,
                    onValueChange = { include = it },
                    label = { Text(str(R.string.sub_include)) },
                    supportingText = { Text(str(R.string.sub_filter_hint)) },
                    enabled = !loading,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !loading && name.isNotBlank() && url.isNotBlank(),
                onClick = {
                    if (!ShareUri.isHttpUrl(url)) {
                        error = str(R.string.sub_url_invalid)
                        return@Button
                    }
                    loading = true
                    error = null
                    scope.launch {
                        onConfirm(name, url, userAgent, include, exclude).onFailure {
                            error = if (initial == null) str(R.string.sub_add_failed, it.message)
                            else str(R.string.sub_update_failed, name, it.message)
                        }
                        loading = false
                    }
                }
            ) {
                Text(if (loading) str(R.string.processing) else if (initial == null) str(R.string.sub_add_update) else str(R.string.save_changes))
            }
        },
        dismissButton = {
            OutlinedButton(enabled = !loading, onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )
}
