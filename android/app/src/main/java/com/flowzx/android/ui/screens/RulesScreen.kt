package com.flowzx.android.ui.screens

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.RuleType
import com.flowzx.android.model.ServerNode
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors

private enum class RuleFilter(val label: String) {
    ALL("全部"),
    PROXY("代理"),
    DIRECT("直连"),
    REJECT("拦截")
}

private data class ScenePreset(
    val title: String,
    val desc: String,
    val rules: List<RoutingRule>
)

private val SCENE_PRESETS = listOf(
    ScenePreset(
        title = "AI 服务",
        desc = "OpenAI / ChatGPT / Claude / Gemini",
        rules = listOf(
            RoutingRule(type = "geosite", value = "openai", action = "proxy", note = "OpenAI / ChatGPT"),
            RoutingRule(type = "domain_suffix", value = "anthropic.com", action = "proxy", note = "Claude"),
            RoutingRule(type = "domain_suffix", value = "claude.ai", action = "proxy", note = "Claude"),
            RoutingRule(type = "domain_suffix", value = "gemini.google.com", action = "proxy", note = "Gemini")
        )
    ),
    ScenePreset(
        title = "流媒体",
        desc = "YouTube / Netflix / Disney+ / TikTok",
        rules = listOf(
            RoutingRule(type = "geosite", value = "youtube", action = "proxy", note = "YouTube"),
            RoutingRule(type = "geosite", value = "netflix", action = "proxy", note = "Netflix"),
            RoutingRule(type = "geosite", value = "disney", action = "proxy", note = "Disney+"),
            RoutingRule(type = "geosite", value = "tiktok", action = "proxy", note = "TikTok")
        )
    ),
    ScenePreset(
        title = "社交与开发",
        desc = "Telegram / GitHub / Google / Discord",
        rules = listOf(
            RoutingRule(type = "geosite", value = "telegram", action = "proxy", note = "Telegram"),
            RoutingRule(type = "geosite", value = "github", action = "proxy", note = "GitHub"),
            RoutingRule(type = "geosite", value = "google", action = "proxy", note = "Google"),
            RoutingRule(type = "domain_suffix", value = "discord.com", action = "proxy", note = "Discord")
        )
    ),
    ScenePreset(
        title = "隐私与广告拦截",
        desc = "屏蔽常见广告与遥测域名",
        rules = listOf(
            RoutingRule(type = "geosite", value = "category-ads-all", action = "reject", note = "广告拦截")
        )
    )
)

@Composable
fun RulesScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val rules by repository.rules.collectAsState()
    val servers by repository.servers.collectAsState()
    val settings by repository.settings.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(RuleFilter.ALL) }
    var editingRule by remember { mutableStateOf<RoutingRule?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showPresetsDialog by remember { mutableStateOf(false) }
    var showTesterDialog by remember { mutableStateOf(false) }

    val filteredRules = remember(rules, searchQuery, filter) {
        val q = searchQuery.trim().lowercase()
        rules.filter { r ->
            val matchFilter = when (filter) {
                RuleFilter.ALL -> true
                RuleFilter.PROXY -> r.action == "proxy" || r.action == "node"
                RuleFilter.DIRECT -> r.action == "direct"
                RuleFilter.REJECT -> r.action == "reject"
            }
            val matchQuery = q.isEmpty() ||
                r.value.lowercase().contains(q) ||
                r.type.lowercase().contains(q) ||
                r.note.lowercase().contains(q)
            matchFilter && matchQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header + Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("分流规则", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("${rules.count { it.enabled }} / ${rules.size} 条已启用", fontSize = 12.sp, color = c.fgFaint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { showTesterDialog = true }) {
                    Icon(Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = "测试命中", tint = c.flow)
                }
                IconButton(onClick = { showPresetsDialog = true }) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "场景预设", tint = c.fgDim)
                }
                Button(
                    onClick = { showAddDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("规则", fontSize = 12.sp)
                }
            }
        }

        // Search + Filter
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("搜索域名、IP、规则集或备注...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        ConduitSegmentedControl(
            items = RuleFilter.entries,
            selected = filter,
            labelOf = { it.label },
            onSelect = { filter = it }
        )

        // Rules list + Final fallback card
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(filteredRules, key = { _, it -> it.id }) { idx, rule ->
                val targetName = if (rule.action == "node") {
                    servers.find { it.id == rule.targetServerId }?.name ?: "指定节点"
                } else null

                val stripeColor = when (rule.action) {
                    "proxy", "node" -> c.flow
                    "direct" -> c.ok
                    else -> c.err
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingRule = rule },
                    shape = RoundedCornerShape(10.dp),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.line)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(if (rule.enabled) stripeColor else c.hair)
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = rule.value,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (rule.enabled) c.fg else c.fgFaint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (rule.note.isNotBlank()) {
                                    Text(rule.note, fontSize = 11.sp, color = c.fgFaint)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ConduitPill(RuleType.fromKey(rule.type).label, c.surface3, c.fgDim)
                                    val (bg, fg, label) = when (rule.action) {
                                        "proxy" -> Triple(c.flowWeak, c.flowHi, "代理")
                                        "node" -> Triple(c.flowWeak, c.flowHi, "节点: $targetName")
                                        "direct" -> Triple(c.okWeak, c.ok, "直连")
                                        else -> Triple(c.errWeak, c.err, "拦截")
                                    }
                                    ConduitPill(label, bg, fg)
                                }
                            }
                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { repository.toggleRule(rule.id) }
                            )
                        }

                        // Priority reorder + delete row
                        if (searchQuery.isBlank() && filter == RuleFilter.ALL) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = c.fgFaint,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { repository.moveRule(rule.id, -1) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "上移", tint = c.fgDim, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { repository.moveRule(rule.id, +1) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "下移", tint = c.fgDim, modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { repository.deleteRule(rule.id) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = c.err, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                    }
                }
            }

            // Final / Default Route fallback card
            item(key = "final_route") {
                ConduitCard {
                    Text("兜底规则（未命中任何规则时）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                    ConduitSegmentedControl(
                        items = listOf("proxy", "direct"),
                        selected = settings.finalRoute,
                        labelOf = { if (it == "proxy") "走代理（黑名单模式）" else "直连（白名单模式）" },
                        onSelect = { route -> repository.updateSettings { it.copy(finalRoute = route) } }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        RuleEditorDialog(
            initial = null,
            servers = servers,
            onDismiss = { showAddDialog = false },
            onSave = { type, value, action, targetId, note ->
                repository.addRule(type, value, action, targetId, note)
                showAddDialog = false
            }
        )
    }

    editingRule?.let { rule ->
        RuleEditorDialog(
            initial = rule,
            servers = servers,
            onDismiss = { editingRule = null },
            onSave = { type, value, action, targetId, note ->
                repository.updateRule(
                    rule.copy(
                        type = type,
                        value = value.trim(),
                        action = action,
                        targetServerId = if (action == "node") targetId else null,
                        note = note.trim()
                    )
                )
                editingRule = null
            }
        )
    }

    if (showPresetsDialog) {
        AlertDialog(
            onDismissRequest = { showPresetsDialog = false },
            title = { Text("一键场景预设", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SCENE_PRESETS.forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    repository.addPresetRules(preset.rules)
                                    showPresetsDialog = false
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = c.surface2,
                            border = BorderStroke(1.dp, c.line)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(preset.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
                                Text(preset.desc, fontSize = 11.sp, color = c.fgFaint)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetsDialog = false }) { Text("关闭") }
            }
        )
    }

    if (showTesterDialog) {
        var testInput by remember { mutableStateOf("") }
        var tested by remember { mutableStateOf(false) }
        val matched = remember(testInput, tested, rules) {
            if (tested && testInput.isNotBlank()) repository.matchRule(testInput) else null
        }

        AlertDialog(
            onDismissRequest = { showTesterDialog = false },
            title = { Text("规则命中测试器", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = testInput,
                        onValueChange = {
                            testInput = it
                            tested = false
                        },
                        label = { Text("输入域名、IP 或包名（如 chatgpt.com）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (tested && testInput.isNotBlank()) {
                        if (matched != null) {
                            ConduitPill(
                                text = "命中：${RuleType.fromKey(matched.type).label} ${matched.value} → ${matched.action.uppercase()}",
                                bgColor = c.okWeak,
                                fgColor = c.ok
                            )
                        } else {
                            ConduitPill(
                                text = "未命中规则 → 走兜底：${if (settings.finalRoute == "proxy") "代理" else "直连"}",
                                bgColor = c.warnWeak,
                                fgColor = c.warn
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { tested = true }) { Text("测试") }
            },
            dismissButton = {
                TextButton(onClick = { showTesterDialog = false }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun RuleEditorDialog(
    initial: RoutingRule?,
    servers: List<ServerNode>,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String?, String) -> Unit
) {
    val c = LocalConduitColors.current
    val context = LocalContext.current
    var ruleType by remember { mutableStateOf(RuleType.fromKey(initial?.type ?: "domain_suffix")) }
    var value by remember { mutableStateOf(initial?.value ?: "") }
    var action by remember { mutableStateOf(initial?.action ?: "proxy") }
    var targetServerId by remember { mutableStateOf(initial?.targetServerId ?: servers.firstOrNull()?.id) }
    var note by remember { mutableStateOf(initial?.note ?: "") }
    var showAppPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增分流规则" else "编辑分流规则", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("规则类型", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RuleType.entries.forEach { t ->
                        val selected = t == ruleType
                        ConduitPill(
                            text = t.label,
                            bgColor = if (selected) c.flow else c.surface2,
                            fgColor = if (selected) Color.White else c.fgDim,
                            modifier = Modifier.clickable { ruleType = t }
                        )
                    }
                }

                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(ruleType.hint) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (ruleType == RuleType.PACKAGE_NAME) {
                    OutlinedButton(
                        onClick = { showAppPicker = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("从已安装应用选择", fontSize = 12.sp)
                    }
                }

                Text("匹配动作", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                ConduitSegmentedControl(
                    items = listOf("proxy", "node", "direct", "reject"),
                    selected = action,
                    labelOf = {
                        when (it) {
                            "proxy" -> "代理"
                            "node" -> "指定节点"
                            "direct" -> "直连"
                            else -> "拦截"
                        }
                    },
                    onSelect = { action = it }
                )

                if (action == "node") {
                    if (servers.isEmpty()) {
                        Text("暂无可选节点，请先添加订阅或节点。", fontSize = 11.sp, color = c.warn)
                    } else {
                        Text("选择出口节点", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            servers.forEach { srv ->
                                val sel = srv.id == targetServerId
                                ConduitPill(
                                    text = srv.name,
                                    bgColor = if (sel) c.flow else c.surface2,
                                    fgColor = if (sel) Color.White else c.fgDim,
                                    modifier = Modifier.clickable { targetServerId = srv.id }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选，如 GPT 专用）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = value.isNotBlank(),
                onClick = { onSave(ruleType.key, value, action, targetServerId, note) }
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )

    if (showAppPicker) {
        val installedApps = remember {
            val pm = context.packageManager
            pm.getInstalledApplications(0)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .map { pm.getApplicationLabel(it).toString() to it.packageName }
                .sortedBy { it.first.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            title = { Text("选择已安装应用", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(installedApps) { _, (label, pkg) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    value = pkg
                                    if (note.isBlank()) note = label
                                    showAppPicker = false
                                }
                                .padding(vertical = 6.dp)
                        ) {
                            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.fg)
                            Text(pkg, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = c.fgFaint)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppPicker = false }) { Text("关闭") }
            }
        )
    }
}
