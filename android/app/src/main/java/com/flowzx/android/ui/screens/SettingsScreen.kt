package com.flowzx.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.BuildConfig
import com.flowzx.android.R
import com.flowzx.android.data.AppUpdater
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.ReleaseUpdateInfo
import com.flowzx.android.data.ShareUri
import com.flowzx.android.i18n.AppLanguage
import com.flowzx.android.i18n.I18n
import com.flowzx.android.i18n.str
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.LogLevel
import com.flowzx.android.model.PerAppMode
import com.flowzx.android.model.SubProxyPolicy
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.ui.components.AppPickerDialog
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitChip
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.ConfirmDialog
import com.flowzx.android.ui.components.formatBytes
import com.flowzx.android.ui.theme.LocalConduitColors
import com.flowzx.android.vpn.DnsAddress
import kotlinx.coroutines.launch

private data class TextEditPrompt(
    val title: String,
    val label: String,
    val initial: String,
    val presets: List<Pair<String, String>> = emptyList(),
    val numericOnly: Boolean = false,
    val validate: (String) -> String? = { null },
    val onSave: (String) -> Unit
)

@Composable
fun SettingsScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settings.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var editPrompt by remember { mutableStateOf<TextEditPrompt?>(null) }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMsg by remember { mutableStateOf<String?>(null) }
    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var isDownloadingApk by remember { mutableStateOf(false) }
    var dlDoneBytes by remember { mutableLongStateOf(0L) }
    var dlTotalBytes by remember { mutableLongStateOf(0L) }
    var dlError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(str(R.string.tab_settings), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)

        // 1. 外观主题
        ConduitCard {
            SectionTitle(str(R.string.appearance), Icons.Rounded.Palette)
            ConduitSegmentedControl(
                items = ThemeMode.entries,
                selected = settings.themeMode,
                labelOf = { it.label },
                onSelect = { repository.setThemeMode(it) }
            )
            HorizontalDivider(color = c.hair)
            Text(str(R.string.language), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AppLanguage.entries.forEach { lang ->
                    ConduitChip(lang.nativeName.ifEmpty { str(R.string.follow_system) }, I18n.language == lang) {
                        I18n.select(context, lang)
                    }
                }
            }
        }

        // 2. DNS 设置（对齐 PC 版可自定义 DNS）
        ConduitCard {
            SectionTitle(str(R.string.dns_settings), Icons.Rounded.Dns)

            SettingValueRow(
                title = str(R.string.dns_remote),
                subtitle = str(R.string.dns_remote_desc),
                value = settings.remoteDns,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.dns_remote),
                        label = str(R.string.dns_address),
                        initial = settings.remoteDns,
                        presets = listOf(
                            "Cloudflare DoH" to "https://1.1.1.1/dns-query",
                            "Google DoH" to "https://dns.google/dns-query",
                            "Quad9 DoH" to "https://dns.quad9.net/dns-query"
                        ),
                        validate = { DnsAddress.error(it, viaProxy = true) },
                        onSave = { v ->
                            if (v.isNotBlank()) repository.updateSettings { it.copy(remoteDns = v.trim()) }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            SettingValueRow(
                title = str(R.string.dns_direct),
                subtitle = str(R.string.dns_direct_desc),
                value = settings.directDns,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.dns_direct),
                        label = str(R.string.dns_address),
                        initial = settings.directDns,
                        presets = listOf(
                            str(R.string.dns_ali_doh) to "https://223.5.5.5/dns-query",
                            str(R.string.dns_tencent_doh) to "https://doh.pub/dns-query",
                            str(R.string.dns_ali_udp) to "223.5.5.5"
                        ),
                        validate = { DnsAddress.error(it, viaProxy = false) },
                        onSave = { v ->
                            if (v.isNotBlank()) repository.updateSettings { it.copy(directDns = v.trim()) }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.fakeip),
                subtitle = str(R.string.fakeip_desc),
                checked = settings.fakeIpEnabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(fakeIpEnabled = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.sniffing),
                subtitle = str(R.string.sniffing_desc),
                checked = settings.dnsSniffing,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(dnsSniffing = enabled) }
                }
            )
        }

        // 3. TUN 与网络设置
        ConduitCard {
            SectionTitle(str(R.string.tun_network), Icons.Rounded.Router)

            SettingValueRow(
                title = "TUN MTU",
                subtitle = str(R.string.mtu_desc),
                value = settings.mtu.toString(),
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.mtu_custom),
                        label = "MTU (576 - 65535)",
                        initial = settings.mtu.toString(),
                        presets = listOf(str(R.string.mtu_default) to "9000", "1500" to "1500", "1420" to "1420"),
                        numericOnly = true,
                        onSave = { v ->
                            v.toIntOrNull()?.coerceIn(576, 65535)?.let { mtu ->
                                repository.updateSettings { it.copy(mtu = mtu) }
                            }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            SettingValueRow(
                title = str(R.string.mixed_port),
                subtitle = str(R.string.mixed_port_desc),
                value = settings.mixedPort.toString(),
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.mixed_port_title),
                        label = str(R.string.port_range),
                        initial = settings.mixedPort.toString(),
                        presets = listOf(str(R.string.port_default) to "7890", "10808" to "10808", "2080" to "2080"),
                        numericOnly = true,
                        onSave = { v ->
                            v.toIntOrNull()?.coerceIn(1024, 65535)?.let { port ->
                                repository.updateSettings { it.copy(mixedPort = port) }
                            }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.allow_lan),
                subtitle = str(R.string.allow_lan_desc),
                checked = settings.allowLan,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(allowLan = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.boot_start),
                subtitle = str(R.string.boot_start_desc),
                checked = settings.autoStartOnBoot,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(autoStartOnBoot = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.per_app),
                subtitle = str(R.string.per_app_desc),
                checked = settings.perAppProxyEnabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(perAppProxyEnabled = enabled) }
                }
            )
            if (settings.perAppProxyEnabled) {
                ConduitSegmentedControl(
                    items = PerAppMode.entries,
                    selected = settings.perAppMode,
                    labelOf = { it.label },
                    onSelect = { m -> repository.updateSettings { it.copy(perAppMode = m) } }
                )
                SettingValueRow(
                    title = str(R.string.choose_apps),
                    subtitle = if (settings.perAppMode == PerAppMode.ONLY && settings.perAppPackages.isEmpty())
                        str(R.string.per_app_empty) else str(R.string.tap_to_change),
                    value = str(R.string.apps_selected, settings.perAppPackages.size),
                    onClick = { showAppPicker = true }
                )
            }
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.bypass_lan),
                subtitle = str(R.string.bypass_lan_desc),
                checked = settings.bypassLan,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(bypassLan = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.ipv6),
                subtitle = str(R.string.ipv6_desc),
                checked = settings.ipv6Enabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(ipv6Enabled = enabled) }
                }
            )
        }

        // 4. 订阅与测速
        ConduitCard {
            SectionTitle(str(R.string.subs_and_test), Icons.Rounded.CloudDownload)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(str(R.string.sub_policy), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
                ConduitSegmentedControl(
                    items = SubProxyPolicy.entries,
                    selected = settings.subProxyPolicy,
                    labelOf = { it.label },
                    onSelect = { p -> repository.updateSettings { it.copy(subProxyPolicy = p) } }
                )
            }
            HorizontalDivider(color = c.hair)

            SettingValueRow(
                title = str(R.string.default_ua),
                subtitle = str(R.string.default_ua_desc),
                value = settings.defaultUserAgent,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.default_ua),
                        label = "User-Agent",
                        initial = settings.defaultUserAgent,
                        presets = listOf(
                            "FlowZX" to "FlowZX-Android/${BuildConfig.VERSION_NAME}",
                            "clash-verge" to "clash-verge/v1.7.7"
                        ),
                        onSave = { v ->
                            if (v.isNotBlank()) repository.updateSettings { it.copy(defaultUserAgent = v.trim()) }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            SettingValueRow(
                title = str(R.string.test_url),
                subtitle = str(R.string.test_url_desc),
                value = settings.speedTestUrl,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = str(R.string.test_url),
                        label = str(R.string.test_url_label),
                        initial = settings.speedTestUrl,
                        presets = listOf(
                            "Google 204" to "https://www.gstatic.com/generate_204",
                            "Cloudflare" to "https://cp.cloudflare.com/generate_204",
                            "Apple" to "https://captive.apple.com/hotspot-detect.html"
                        ),
                        validate = { v ->
                            if (ShareUri.isHttpUrl(v)) null
                            else str(R.string.url_invalid)
                        },
                        onSave = { v ->
                            if (v.isNotBlank()) repository.updateSettings { it.copy(speedTestUrl = v.trim()) }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(str(R.string.auto_update_interval), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
                ConduitSegmentedControl(
                    items = listOf(0, 6, 12, 24),
                    selected = settings.autoUpdateHours,
                    labelOf = { if (it == 0) str(R.string.never) else "${it}h" },
                    onSelect = { h -> repository.updateSettings { it.copy(autoUpdateHours = h) } }
                )
            }
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = str(R.string.failover),
                subtitle = str(R.string.failover_desc),
                checked = settings.autoFailover,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(autoFailover = enabled) }
                }
            )
        }

        // 5. 内核与日志
        ConduitCard {
            SectionTitle(str(R.string.core_logs), Icons.Rounded.Memory)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(str(R.string.log_level), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
                ConduitSegmentedControl(
                    items = LogLevel.entries,
                    selected = settings.logLevel,
                    labelOf = { it.label },
                    onSelect = { lv -> repository.updateSettings { it.copy(logLevel = lv) } }
                )
            }
        }

        // 6. 关于 & 重置
        ConduitCard {
            SectionTitle(str(R.string.about), Icons.Rounded.Info)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.version), fontSize = 13.sp, color = c.fgDim)
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = c.fg
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.core), fontSize = 13.sp, color = c.fgDim)
                Text("Xray", fontSize = 13.sp, color = c.flowHi, fontWeight = FontWeight.Medium)
            }
            updateStatusMsg?.let { msg ->
                Text(msg, fontSize = 12.sp, color = c.ok)
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !isCheckingUpdate,
                colors = ButtonDefaults.buttonColors(containerColor = c.flow, contentColor = Color.White),
                onClick = {
                    isCheckingUpdate = true
                    updateStatusMsg = null
                    dlError = null
                    scope.launch {
                        AppUpdater.checkLatestRelease()
                            .onSuccess { info ->
                                if (info.hasUpdate) {
                                    updateInfo = info
                                } else {
                                    updateStatusMsg = str(R.string.up_to_date, BuildConfig.VERSION_NAME)
                                }
                            }
                            .onFailure { err ->
                                updateStatusMsg = str(R.string.update_check_failed, err.message)
                            }
                        isCheckingUpdate = false
                    }
                }
            ) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (isCheckingUpdate) str(R.string.checking_update) else str(R.string.check_update), fontSize = 13.sp)
            }
            HorizontalDivider(color = c.hair)
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    confirmReset = true
                }
            ) {
                Text(str(R.string.reset_settings), color = c.err, fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    // Update Available & In-App Downloader Dialog
    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingApk) updateInfo = null },
            title = { Text(str(R.string.new_version, info.version), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = str(R.string.current_version, BuildConfig.VERSION_NAME) +
                            if (info.apkSizeBytes > 0L) str(R.string.package_size, formatBytes(info.apkSizeBytes)) else "",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        color = c.fgDim
                    )
                    if (info.releaseNotes.isNotBlank()) {
                        Text(
                            text = info.releaseNotes.take(400),
                            fontSize = 12.sp,
                            color = c.fg
                        )
                    }
                    if (isDownloadingApk) {
                        val ratio = if (dlTotalBytes > 0L) (dlDoneBytes.toFloat() / dlTotalBytes.toFloat()).coerceIn(0f, 1f) else 0f
                        val pct = (ratio * 100).toInt()
                        Text(
                            text = str(R.string.downloading_progress, formatBytes(dlDoneBytes), if (dlTotalBytes > 0L) formatBytes(dlTotalBytes) else "?", pct),
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = c.flowHi
                        )
                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = c.flow,
                            trackColor = c.surface2
                        )
                    }
                    dlError?.let { err ->
                        Text(str(R.string.download_failed, err), fontSize = 12.sp, color = c.err)
                    }
                }
            },
            confirmButton = {
                if (info.apkUrl != null) {
                    Button(
                        enabled = !isDownloadingApk,
                        onClick = {
                            isDownloadingApk = true
                            dlDoneBytes = 0L
                            dlTotalBytes = info.apkSizeBytes
                            dlError = null
                            scope.launch {
                                AppUpdater.downloadApk(context, info.apkUrl, info.version) { done, total ->
                                    dlDoneBytes = done
                                    if (total > 0L) dlTotalBytes = total
                                }.onSuccess { apkFile ->
                                    isDownloadingApk = false
                                    updateInfo = null
                                    AppUpdater.installApk(context, apkFile)
                                }.onFailure { err ->
                                    isDownloadingApk = false
                                    dlError = err.message
                                }
                            }
                        }
                    ) { Text(if (isDownloadingApk) str(R.string.downloading) else str(R.string.download_update)) }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        enabled = !isDownloadingApk,
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl)))
                        }
                    ) { Text(str(R.string.open_browser)) }
                    TextButton(
                        enabled = !isDownloadingApk,
                        onClick = { updateInfo = null }
                    ) { Text(str(R.string.later)) }
                }
            }
        )
    }

    if (confirmReset) {
        ConfirmDialog(
            title = str(R.string.reset_settings),
            text = str(R.string.reset_confirm),
            confirmLabel = str(R.string.reset),
            onDismiss = { confirmReset = false },
            onConfirm = {
                repository.updateSettings { AppSettings() }
                repository.appendLog("INFO", "Settings restored to defaults")
                repository.notify(str(R.string.reset_done))
                confirmReset = false
            }
        )
    }

    if (showAppPicker) {
        AppPickerDialog(
            title = settings.perAppMode.label,
            selected = settings.perAppPackages,
            onDismiss = { showAppPicker = false },
            onConfirm = { picked ->
                repository.updateSettings { it.copy(perAppPackages = picked) }
                showAppPicker = false
            }
        )
    }

    editPrompt?.let { prompt ->
        var text by remember(prompt) { mutableStateOf(prompt.initial) }
        val error = prompt.validate(text)
        AlertDialog(
            onDismissRequest = { editPrompt = null },
            title = { Text(prompt.title, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text(prompt.label) },
                        isError = error != null,
                        supportingText = error?.let { { Text(it) } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (prompt.numericOnly) KeyboardType.Number else KeyboardType.Uri
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (prompt.presets.isNotEmpty()) {
                        Text(str(R.string.quick_presets), fontSize = 12.sp, color = c.fgFaint)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            prompt.presets.forEach { (label, presetVal) ->
                                ConduitChip(label, text == presetVal) { text = presetVal }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = error == null, onClick = {
                    prompt.onSave(text)
                    editPrompt = null
                }) { Text(str(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { editPrompt = null }) { Text(str(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String, icon: ImageVector) {
    val c = LocalConduitColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(c.flowWeak),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = c.flowHi, modifier = Modifier.size(15.dp))
        }
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.fg)
    }
}

@Composable
private fun SettingValueRow(
    title: String,
    subtitle: String,
    value: String,
    onClick: () -> Unit
) {
    val c = LocalConduitColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.fg)
        Text(subtitle, fontSize = 12.sp, color = c.fgFaint)
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = c.flowHi,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val c = LocalConduitColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.fg)
            Text(subtitle, fontSize = 12.sp, color = c.fgFaint)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
