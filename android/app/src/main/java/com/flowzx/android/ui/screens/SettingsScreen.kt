package com.flowzx.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import com.flowzx.android.data.AppUpdater
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.ReleaseUpdateInfo
import com.flowzx.android.data.ShareUri
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.LogLevel
import com.flowzx.android.model.PerAppMode
import com.flowzx.android.model.SubProxyPolicy
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.ui.components.AppPickerDialog
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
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
        Text("设置", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)

        // 1. 外观主题
        ConduitCard {
            SectionTitle("外观主题", Icons.Rounded.Palette)
            ConduitSegmentedControl(
                items = ThemeMode.entries,
                selected = settings.themeMode,
                labelOf = { it.label },
                onSelect = { repository.setThemeMode(it) }
            )
        }

        // 2. DNS 设置（对齐 PC 版可自定义 DNS）
        ConduitCard {
            SectionTitle("DNS 设置", Icons.Rounded.Dns)

            SettingValueRow(
                title = "远程 / 代理 DNS",
                subtitle = "用于解析海外及代理域名（支持 DoH / TCP / UDP，可自定义端口）",
                value = settings.remoteDns,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "远程 / 代理 DNS",
                        label = "DNS 服务器地址",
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
                title = "直连 / 国内 DNS",
                subtitle = "用于解析国内直连域名（支持 DoH / DoQ / TCP / UDP，可自定义端口）",
                value = settings.directDns,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "直连 / 国内 DNS",
                        label = "DNS 服务器地址",
                        initial = settings.directDns,
                        presets = listOf(
                            "阿里 DoH" to "https://223.5.5.5/dns-query",
                            "腾讯 DoH" to "https://doh.pub/dns-query",
                            "阿里 UDP" to "223.5.5.5"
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
                title = "启用 FakeIP",
                subtitle = "使用虚拟 IP 池加速 DNS 响应并减少泄漏",
                checked = settings.fakeIpEnabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(fakeIpEnabled = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = "DNS 域名嗅探 (Sniffing)",
                subtitle = "从 TLS SNI / HTTP Host 提取真实域名用于规则匹配",
                checked = settings.dnsSniffing,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(dnsSniffing = enabled) }
                }
            )
        }

        // 3. TUN 与网络设置
        ConduitCard {
            SectionTitle("TUN 与网络", Icons.Rounded.Router)

            SettingValueRow(
                title = "TUN MTU",
                subtitle = "虚拟网卡最大传输单元（默认 9000，兼容性问题可改 1500）",
                value = settings.mtu.toString(),
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "自定义 TUN MTU",
                        label = "MTU (576 - 65535)",
                        initial = settings.mtu.toString(),
                        presets = listOf("9000 (默认)" to "9000", "1500" to "1500", "1420" to "1420"),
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
                title = "本地混合代理端口 (Mixed Port)",
                subtitle = "同时提供 HTTP / SOCKS5 本地入站端口",
                value = settings.mixedPort.toString(),
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "本地混合代理端口",
                        label = "端口号 (1024 - 65535)",
                        initial = settings.mixedPort.toString(),
                        presets = listOf("7890 (默认)" to "7890", "10808" to "10808", "2080" to "2080"),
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
                title = "允许局域网共享 (Allow LAN)",
                subtitle = "允许同局域网设备通过本地混合端口连接",
                checked = settings.allowLan,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(allowLan = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = "开机自启 VPN",
                subtitle = "手机开机完成后自动连接 FlowZX（需已授予 VPN 权限）",
                checked = settings.autoStartOnBoot,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(autoStartOnBoot = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = "分应用代理 (Per-App VPN)",
                subtitle = "仅代理或绕过指定应用",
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
                    title = "选择应用",
                    subtitle = if (settings.perAppMode == PerAppMode.ONLY && settings.perAppPackages.isEmpty())
                        "尚未选择应用，当前无法连接" else "点按修改",
                    value = "已选 ${settings.perAppPackages.size} 个",
                    onClick = { showAppPicker = true }
                )
            }
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = "绕过局域网地址",
                subtitle = "私有网段直连，不进入 TUN 隧道",
                checked = settings.bypassLan,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(bypassLan = enabled) }
                }
            )
            HorizontalDivider(color = c.hair)

            SettingToggleRow(
                title = "启用 IPv6 路由",
                subtitle = "为 TUN 接口分配 IPv6 地址与默认路由",
                checked = settings.ipv6Enabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(ipv6Enabled = enabled) }
                }
            )
        }

        // 4. 订阅与测速
        ConduitCard {
            SectionTitle("订阅与测速", Icons.Rounded.CloudDownload)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("订阅更新代理策略", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
                ConduitSegmentedControl(
                    items = SubProxyPolicy.entries,
                    selected = settings.subProxyPolicy,
                    labelOf = { it.label },
                    onSelect = { p -> repository.updateSettings { it.copy(subProxyPolicy = p) } }
                )
            }
            HorizontalDivider(color = c.hair)

            SettingValueRow(
                title = "全局默认 User-Agent",
                subtitle = "拉取订阅时的默认 UA（单订阅可单独覆盖）",
                value = settings.defaultUserAgent,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "全局默认 User-Agent",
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
                title = "延迟测速 URL",
                subtitle = "URL-Test / 节点测速使用的探测地址",
                value = settings.speedTestUrl,
                onClick = {
                    editPrompt = TextEditPrompt(
                        title = "延迟测速 URL",
                        label = "HTTP 204 探测地址",
                        initial = settings.speedTestUrl,
                        presets = listOf(
                            "Google 204" to "https://www.gstatic.com/generate_204",
                            "Cloudflare" to "https://cp.cloudflare.com/generate_204",
                            "Apple" to "https://captive.apple.com/hotspot-detect.html"
                        ),
                        validate = { v ->
                            if (ShareUri.isHttpUrl(v)) null
                            else "请输入 http:// 或 https:// 开头的完整地址"
                        },
                        onSave = { v ->
                            if (v.isNotBlank()) repository.updateSettings { it.copy(speedTestUrl = v.trim()) }
                        }
                    )
                }
            )
            HorizontalDivider(color = c.hair)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("自动更新订阅间隔", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
                ConduitSegmentedControl(
                    items = listOf(0, 6, 12, 24),
                    selected = settings.autoUpdateHours,
                    labelOf = { if (it == 0) "关闭" else "${it}h" },
                    onSelect = { h -> repository.updateSettings { it.copy(autoUpdateHours = h) } }
                )
            }
        }

        // 5. 内核与日志
        ConduitCard {
            SectionTitle("内核与日志", Icons.Rounded.Memory)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("日志级别", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = c.fg)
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
            SectionTitle("关于 FlowZX for Android", Icons.Rounded.Info)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("版本", fontSize = 13.sp, color = c.fgDim)
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = c.fg
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("内核架构", fontSize = 13.sp, color = c.fgDim)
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
                                    updateStatusMsg = "已是最新版本 (v${BuildConfig.VERSION_NAME})"
                                }
                            }
                            .onFailure { err ->
                                updateStatusMsg = "检查更新失败：${err.message}"
                            }
                        isCheckingUpdate = false
                    }
                }
            ) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(if (isCheckingUpdate) "正在检查更新..." else "检查更新", fontSize = 13.sp)
            }
            HorizontalDivider(color = c.hair)
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    confirmReset = true
                }
            ) {
                Text("恢复默认设置", color = c.err, fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    // Update Available & In-App Downloader Dialog
    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { if (!isDownloadingApk) updateInfo = null },
            title = { Text("发现新版本 v${info.version}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "当前版本：v${BuildConfig.VERSION_NAME}" +
                            if (info.apkSizeBytes > 0L) " · 安装包 ${formatBytes(info.apkSizeBytes)}" else "",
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
                            text = "下载中 ${formatBytes(dlDoneBytes)} / ${if (dlTotalBytes > 0L) formatBytes(dlTotalBytes) else "?"} ($pct%)",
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
                        Text("下载失败：$err", fontSize = 12.sp, color = c.err)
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
                    ) { Text(if (isDownloadingApk) "下载中..." else "立即下载更新") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        enabled = !isDownloadingApk,
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl)))
                        }
                    ) { Text("浏览器打开") }
                    TextButton(
                        enabled = !isDownloadingApk,
                        onClick = { updateInfo = null }
                    ) { Text("稍后") }
                }
            }
        )
    }

    if (confirmReset) {
        ConfirmDialog(
            title = "恢复默认设置",
            text = "DNS、网络、分应用代理等设置都会恢复默认。节点、订阅和规则不受影响。",
            confirmLabel = "恢复默认",
            onDismiss = { confirmReset = false },
            onConfirm = {
                repository.updateSettings { AppSettings() }
                repository.appendLog("INFO", "Settings restored to defaults")
                repository.notify("已恢复默认设置")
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
                        Text("快捷预设", fontSize = 11.sp, color = c.fgFaint)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            prompt.presets.forEach { (label, presetVal) ->
                                ConduitPill(
                                    text = label,
                                    bgColor = c.flowWeak,
                                    fgColor = c.flowHi,
                                    modifier = Modifier.clickable { text = presetVal }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = error == null, onClick = {
                    prompt.onSave(text)
                    editPrompt = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editPrompt = null }) { Text("取消") }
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
        Text(subtitle, fontSize = 11.sp, color = c.fgFaint)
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
            Text(subtitle, fontSize = 11.sp, color = c.fgFaint)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
