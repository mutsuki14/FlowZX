package com.flowzx.android.ui.screens

import androidx.annotation.StringRes
import android.os.Build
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
import androidx.compose.runtime.produceState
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
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.i18n.str
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.RuleType
import com.flowzx.android.model.ServerNode
import com.flowzx.android.ui.components.AppPickerDialog
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitChip
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors
import com.flowzx.android.vpn.GeoAssets
import com.flowzx.android.vpn.GeoCodes
import com.flowzx.android.vpn.OutboundBuilder
import com.flowzx.android.vpn.RuleValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class RuleFilter(@StringRes private val labelRes: Int) {
    ALL(R.string.all),
    PROXY(R.string.proxy),
    DIRECT(R.string.direct),
    REJECT(R.string.reject);

    val label: String get() = str(labelRes)
}

private data class ScenePreset(
    val title: String,
    val desc: String,
    val rules: List<RoutingRule>
)

private fun scenePresets() = listOf(
    ScenePreset(
        title = str(R.string.preset_ai),
        desc = "OpenAI / ChatGPT / Claude / Gemini",
        rules = listOf(
            RoutingRule(type = "geosite", value = "openai", action = "proxy", note = "OpenAI / ChatGPT"),
            RoutingRule(type = "domain_suffix", value = "anthropic.com", action = "proxy", note = "Claude"),
            RoutingRule(type = "domain_suffix", value = "claude.ai", action = "proxy", note = "Claude"),
            RoutingRule(type = "domain_suffix", value = "gemini.google.com", action = "proxy", note = "Gemini")
        )
    ),
    ScenePreset(
        title = str(R.string.preset_media),
        desc = "YouTube / Netflix / Disney+ / TikTok",
        rules = listOf(
            RoutingRule(type = "geosite", value = "youtube", action = "proxy", note = "YouTube"),
            RoutingRule(type = "geosite", value = "netflix", action = "proxy", note = "Netflix"),
            RoutingRule(type = "geosite", value = "disney", action = "proxy", note = "Disney+"),
            RoutingRule(type = "geosite", value = "tiktok", action = "proxy", note = "TikTok")
        )
    ),
    ScenePreset(
        title = str(R.string.preset_social),
        desc = "Telegram / GitHub / Google / Discord",
        rules = listOf(
            RoutingRule(type = "geosite", value = "telegram", action = "proxy", note = "Telegram"),
            RoutingRule(type = "geosite", value = "github", action = "proxy", note = "GitHub"),
            RoutingRule(type = "geosite", value = "google", action = "proxy", note = "Google"),
            RoutingRule(type = "domain_suffix", value = "discord.com", action = "proxy", note = "Discord")
        )
    ),
    ScenePreset(
        title = str(R.string.preset_ads),
        desc = str(R.string.preset_ads_desc),
        rules = listOf(
            RoutingRule(type = "geosite", value = "category-ads-all", action = "reject", note = str(R.string.ad_block))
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
                Text(str(R.string.rules_title), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text(str(R.string.rules_enabled, rules.count { it.enabled }, rules.size), fontSize = 12.sp, color = c.fgFaint)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { showTesterDialog = true }) {
                    Icon(Icons.AutoMirrored.Rounded.ManageSearch, contentDescription = str(R.string.test_match), tint = c.flow)
                }
                IconButton(onClick = { showPresetsDialog = true }) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = str(R.string.presets), tint = c.fgDim)
                }
                Button(
                    onClick = { showAddDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(str(R.string.tab_rules), fontSize = 12.sp)
                }
            }
        }

        // Search + Filter
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(str(R.string.search_rules), fontSize = 13.sp) },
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
                    servers.find { it.id == rule.targetServerId }?.name ?: str(R.string.specific_node)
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
                                    Text(rule.note, fontSize = 12.sp, color = c.fgFaint)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ConduitPill(RuleType.fromKey(rule.type).label, c.surface3, c.fgDim)
                                    val (bg, fg, label) = when (rule.action) {
                                        "proxy" -> Triple(c.flowWeak, c.flowHi, str(R.string.proxy))
                                        "node" -> Triple(c.flowWeak, c.flowHi, str(R.string.node_label, targetName))
                                        "direct" -> Triple(c.okWeak, c.ok, str(R.string.direct))
                                        else -> Triple(c.errWeak, c.err, str(R.string.reject))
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
                                    fontSize = 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = c.fgFaint,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { repository.moveRule(rule.id, -1) }
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = str(R.string.move_up), tint = c.fgDim, modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = { repository.moveRule(rule.id, +1) }
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = str(R.string.move_down), tint = c.fgDim, modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = { repository.deleteRule(rule.id) }
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = str(R.string.delete), tint = c.err, modifier = Modifier.size(20.dp))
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
                    Text(str(R.string.final_rule), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                    ConduitSegmentedControl(
                        items = listOf("proxy", "direct"),
                        selected = settings.finalRoute,
                        labelOf = { if (it == "proxy") str(R.string.final_proxy) else str(R.string.final_direct) },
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
            title = { Text(str(R.string.presets_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    scenePresets().forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val added = repository.addPresetRules(preset.rules)
                                    repository.notify(if (added > 0) str(R.string.rules_added, added) else str(R.string.rules_exist))
                                    showPresetsDialog = false
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = c.surface2,
                            border = BorderStroke(1.dp, c.line)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(preset.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
                                Text(preset.desc, fontSize = 12.sp, color = c.fgFaint)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetsDialog = false }) { Text(str(R.string.close)) }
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
            title = { Text(str(R.string.tester_title), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = testInput,
                        onValueChange = {
                            testInput = it
                            tested = false
                        },
                        label = { Text(str(R.string.tester_input)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(str(R.string.tester_note), fontSize = 12.sp, color = c.fgFaint)
                    if (tested && testInput.isNotBlank()) {
                        if (matched != null) {
                            ConduitPill(
                                text = str(R.string.tester_hit, RuleType.fromKey(matched.type).label, matched.value, matched.action.uppercase()),
                                bgColor = c.okWeak,
                                fgColor = c.ok
                            )
                        } else {
                            ConduitPill(
                                text = str(R.string.tester_miss, if (settings.finalRoute == "proxy") str(R.string.proxy) else str(R.string.direct)),
                                bgColor = c.warnWeak,
                                fgColor = c.warn
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { tested = true }) { Text(str(R.string.test)) }
            },
            dismissButton = {
                TextButton(onClick = { showTesterDialog = false }) { Text(str(R.string.close)) }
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
    val geo by produceState<GeoCodes?>(null) { this.value = withContext(Dispatchers.IO) { GeoAssets.prepare(context) } }
    val problem = remember(ruleType, value, geo) { RuleValidator.error(ruleType.key, value, geo) }
    val usable = remember(servers) { servers.filter { OutboundBuilder.problem(it) == null } }
    val targetMissing = action == "node" && usable.none { it.id == targetServerId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) str(R.string.rule_add) else str(R.string.rule_edit), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(str(R.string.rule_type), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RuleType.entries.forEach { t ->
                        val selected = t == ruleType
                        ConduitChip(t.label, selected) { ruleType = t }
                    }
                }

                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(ruleType.hint) },
                    isError = value.isNotBlank() && problem != null,
                    supportingText = if (value.isNotBlank() && problem != null) ({ Text(problem) }) else null,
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
                        Text(str(R.string.pick_from_apps), fontSize = 12.sp)
                    }
                    if (action != "direct" && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        Text(str(R.string.per_app_android10), fontSize = 12.sp, color = c.warn)
                    }
                }

                Text(str(R.string.rule_action), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                ConduitSegmentedControl(
                    items = listOf("proxy", "node", "direct", "reject"),
                    selected = action,
                    labelOf = {
                        when (it) {
                            "proxy" -> str(R.string.proxy)
                            "node" -> str(R.string.specific_node)
                            "direct" -> str(R.string.direct)
                            else -> str(R.string.reject)
                        }
                    },
                    onSelect = { action = it }
                )

                if (action == "node") {
                    if (usable.isEmpty()) {
                        Text(str(R.string.no_nodes_available), fontSize = 12.sp, color = c.warn)
                    } else {
                        Text(str(R.string.choose_node), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            usable.forEach { srv ->
                                val sel = srv.id == targetServerId
                                ConduitChip(srv.name, sel) { targetServerId = srv.id }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(str(R.string.rule_note)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = problem == null && !targetMissing,
                onClick = { onSave(ruleType.key, value, action, targetServerId, note) }
            ) { Text(str(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(str(R.string.cancel)) }
        }
    )

    if (showAppPicker) {
        AppPickerDialog(
            title = str(R.string.choose_installed_app),
            onDismiss = { showAppPicker = false },
            onPick = { app ->
                value = app.packageName
                if (note.isBlank()) note = app.label
                showAppPicker = false
            }
        )
    }
}
