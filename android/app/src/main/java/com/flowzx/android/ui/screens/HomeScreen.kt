package com.flowzx.android.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.StatusDot
import com.flowzx.android.ui.components.formatBytes
import com.flowzx.android.ui.components.formatSpeed
import com.flowzx.android.ui.theme.LocalConduitColors

@Composable
fun HomeScreen(
    repository: FlowzxRepository,
    onToggleVpn: () -> Unit,
    onNavigateServers: () -> Unit
) {
    val c = LocalConduitColors.current
    val connState by repository.connectionState.collectAsState()
    val servers by repository.servers.collectAsState()
    val selectedId by repository.selectedServerId.collectAsState()
    val settings by repository.settings.collectAsState()
    val traffic by repository.traffic.collectAsState()

    val selectedNode = servers.find { it.id == selectedId }
    val statusColor = when (connState) {
        ConnectionState.CONNECTED -> c.ok
        ConnectionState.CONNECTING -> c.flow
        ConnectionState.ERROR -> c.warn
        ConnectionState.DISCONNECTED -> c.fgFaint
    }
    val statusText = when (connState) {
        ConnectionState.CONNECTED -> "已连接"
        ConnectionState.CONNECTING -> "正在连接..."
        ConnectionState.ERROR -> "连接异常"
        ConnectionState.DISCONNECTED -> "未连接"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "FlowZX",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.fg
                )
                Text(
                    text = "Android · sing-box & Xray",
                    fontSize = 12.sp,
                    color = c.fgFaint
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusDot(color = statusColor)
                Text(
                    text = statusText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (connState == ConnectionState.CONNECTED) c.ok else c.fgDim
                )
            }
        }

        // Main Connection Card (Conduit style)
        ConduitCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onNavigateServers() },
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "当前出口节点",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.fgDim
                    )
                    Text(
                        text = selectedNode?.name ?: "未选择节点（点击添加）",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedNode != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ConduitPill(
                                text = selectedNode.protocol.uppercase(),
                                bgColor = c.flowWeak,
                                fgColor = c.flowHi
                            )
                            ConduitPill(
                                text = selectedNode.effectiveCore().label,
                                bgColor = c.surface3,
                                fgColor = c.fgDim
                            )
                            selectedNode.latencyMs?.let { ms ->
                                ConduitPill(
                                    text = "${ms} ms",
                                    bgColor = if (ms < 200) c.okWeak else c.warnWeak,
                                    fgColor = if (ms < 200) c.ok else c.warn
                                )
                            }
                        }
                    }
                }

                // Player-style circular toggle button matching FlowZX desktop
                val btnBg = when (connState) {
                    ConnectionState.CONNECTED -> c.err
                    ConnectionState.ERROR -> c.warn
                    else -> c.flow
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(btnBg)
                        .clickable { onToggleVpn() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (connState) {
                            ConnectionState.CONNECTED -> Icons.Rounded.Stop
                            ConnectionState.ERROR -> Icons.Rounded.PriorityHigh
                            else -> Icons.Rounded.PlayArrow
                        },
                        contentDescription = "Toggle VPN",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            HorizontalDivider(color = c.hair)

            // Proxy Mode Segmented Control
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "代理模式",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.fgDim
                )
                ConduitSegmentedControl(
                    items = ProxyMode.entries,
                    selected = settings.proxyMode,
                    labelOf = { it.label },
                    onSelect = { repository.setProxyMode(it) }
                )
                Text(
                    text = settings.proxyMode.desc,
                    fontSize = 11.sp,
                    color = c.fgFaint
                )
            }
        }

        // Traffic Telemetry Cards (--dn cyan / --up purple)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ConduitCard(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = c.dn,
                        modifier = Modifier.size(16.dp)
                    )
                    Text("下行速率", fontSize = 11.sp, color = c.fgDim, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = formatSpeed(traffic.downSpeedBps),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = c.dn
                )
                Text(
                    text = "总计 ${formatBytes(traffic.totalDownBytes)}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = c.fgFaint
                )
            }

            ConduitCard(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = null,
                        tint = c.up,
                        modifier = Modifier.size(16.dp)
                    )
                    Text("上行速率", fontSize = 11.sp, color = c.fgDim, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = formatSpeed(traffic.upSpeedBps),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = c.up
                )
                Text(
                    text = "总计 ${formatBytes(traffic.totalUpBytes)}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = c.fgFaint
                )
            }
        }

        // Runtime Summary
        ConduitCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("活跃连接", fontSize = 12.sp, color = c.fgDim)
                Text(
                    text = "${traffic.activeConnections}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = c.fg
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("已导入节点", fontSize = 12.sp, color = c.fgDim)
                Text(
                    text = "${servers.size}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                    color = c.fg
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
