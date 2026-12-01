package com.flowzx.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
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
import com.flowzx.android.BuildConfig
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.theme.LocalConduitColors

@Composable
fun SettingsScreen(repository: FlowzxRepository) {
    val c = LocalConduitColors.current
    val settings by repository.settings.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("设置", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.fg)

        // Appearance
        ConduitCard {
            Text("外观主题", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
            ConduitSegmentedControl(
                items = ThemeMode.entries,
                selected = settings.themeMode,
                labelOf = { it.label },
                onSelect = { repository.setThemeMode(it) }
            )
        }

        // Network & VPN
        ConduitCard {
            Text("VPN 与网络", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)

            SettingToggleRow(
                title = "分应用代理 (Per-App VPN)",
                subtitle = "仅代理或绕过指定 Android 应用",
                checked = settings.perAppProxyEnabled,
                onCheckedChange = { enabled ->
                    repository.updateSettings { it.copy(perAppProxyEnabled = enabled) }
                }
            )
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

        // About
        ConduitCard {
            Text("关于 FlowZX for Android", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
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
                Text("sing-box + Xray", fontSize = 13.sp, color = c.flowHi, fontWeight = FontWeight.Medium)
            }
        }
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
