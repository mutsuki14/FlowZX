package com.flowzx.android.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PriorityHigh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.data.RegionDetector
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.ServerNode
import com.flowzx.android.ui.components.ConduitCard
import com.flowzx.android.ui.components.ConduitPill
import com.flowzx.android.ui.components.ConduitSegmentedControl
import com.flowzx.android.ui.components.SignalBars
import com.flowzx.android.ui.components.StatusDot
import com.flowzx.android.ui.components.TrafficSparkline
import com.flowzx.android.ui.components.formatBytes
import com.flowzx.android.ui.components.formatDuration
import com.flowzx.android.ui.components.formatSpeed
import com.flowzx.android.ui.theme.LocalConduitColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    repository: FlowzxRepository,
    onToggleVpn: () -> Unit,
    onNavigateServers: () -> Unit
) {
    val c = LocalConduitColors.current
    val haptics = LocalHapticFeedback.current
    val connState by repository.connectionState.collectAsState()
    val activeNode by repository.activeNodeName.collectAsState()
    val connError by repository.connectionError.collectAsState()
    val servers by repository.servers.collectAsState()
    val selectedId by repository.selectedServerId.collectAsState()
    val settings by repository.settings.collectAsState()
    val traffic by repository.traffic.collectAsState()

    val selectedNode = servers.find { it.id == selectedId }
    val isConnected = connState == ConnectionState.CONNECTED
    val statusColor = when (connState) {
        ConnectionState.CONNECTED -> c.ok
        ConnectionState.CONNECTING -> c.flow
        ConnectionState.ERROR -> c.warn
        ConnectionState.DISCONNECTED -> c.fgFaint
    }
    val statusText = when (connState) {
        ConnectionState.CONNECTED -> str(R.string.connected)
        ConnectionState.CONNECTING -> str(R.string.connecting)
        ConnectionState.ERROR -> str(R.string.connection_error)
        ConnectionState.DISCONNECTED -> str(R.string.disconnected)
    }

    // Live uptime ticker
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isConnected) {
        while (isConnected) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    val uptimeText = if (isConnected && traffic.connectedSinceMs > 0L) {
        formatDuration(nowMs - traffic.connectedSinceMs)
    } else "00:00:00"

    // Breathing halo animation
    val pulseTransition = rememberInfiniteTransition(label = "hero_pulse")
    val haloScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600),
            repeatMode = RepeatMode.Reverse
        ),
        label = "halo_scale"
    )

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
                Text("FlowZX", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.fg)
                Text("Android · Xray", fontSize = 12.sp, color = c.fgFaint)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusDot(color = statusColor)
                Text(
                    text = if (isConnected) "$statusText · $uptimeText" else statusText,
                    fontSize = 12.sp,
                    fontFamily = if (isConnected) FontFamily.Monospace else FontFamily.Default,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isConnected) c.ok else c.fgDim
                )
            }
        }

        // Hero Connection Card with subtle top radial glow when connected
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = c.surface,
            border = BorderStroke(1.dp, if (isConnected) c.ok.copy(alpha = 0.4f) else c.line)
        ) {
            Column(
                modifier = Modifier
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                (if (isConnected) c.ok else c.flow).copy(alpha = if (isConnected) 0.08f else 0.04f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigateServers() },
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(str(R.string.current_node), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                        Text(
                            text = selectedNode?.name ?: str(R.string.no_node_tap),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedNode != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RegionDetector.badge(selectedNode.name)?.let { region ->
                                    ConduitPill(region, c.surface3, c.fg)
                                }
                                ConduitPill(selectedNode.protocol.uppercase(), c.flowWeak, c.flowHi)
                                selectedNode.latencyMs?.let { ms ->
                                    if (ms == ServerNode.LATENCY_FAILED) {
                                        Text(str(R.string.test_failed), fontSize = 12.sp, color = c.err)
                                    } else {
                                        SignalBars(ms)
                                        Text("${ms}ms", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgDim)
                                    }
                                }
                            }
                        }
                    }

                    // Breathing Halo Connect Button
                    val btnBg = when (connState) {
                        ConnectionState.CONNECTED -> c.err
                        ConnectionState.ERROR -> c.warn
                        else -> c.flow
                    }
                    val haloColor = when (connState) {
                        ConnectionState.CONNECTED -> c.ok
                        ConnectionState.ERROR -> c.warn
                        else -> c.flow
                    }
                    Box(contentAlignment = Alignment.Center) {
                        if (isConnected || connState == ConnectionState.CONNECTING) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .scale(haloScale)
                                    .clip(CircleShape)
                                    .background(haloColor.copy(alpha = 0.16f))
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(btnBg)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggleVpn()
                                },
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
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }

                connError?.let {
                    val prefix = if (connState == ConnectionState.ERROR) str(R.string.connect_failed) else str(R.string.settings_not_applied_using, activeNode ?: str(R.string.previous_connection))
                    Text("$prefix：$it", fontSize = 12.sp, color = c.err)
                }

                HorizontalDivider(color = c.hair)

                // Proxy Mode Segmented Control
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(str(R.string.proxy_mode), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.fgDim)
                    ConduitSegmentedControl(
                        items = ProxyMode.entries,
                        selected = settings.proxyMode,
                        labelOf = { it.label },
                        onSelect = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            repository.setProxyMode(it)
                        }
                    )
                    Text(settings.proxyMode.desc, fontSize = 12.sp, color = c.fgFaint)
                }
            }
        }

        // Traffic Telemetry Card with Dual-Channel Sparkline
        ConduitCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.ArrowDownward, null, tint = c.dn, modifier = Modifier.size(14.dp))
                        Text(str(R.string.download), fontSize = 12.sp, color = c.fgDim, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = formatSpeed(traffic.downSpeedBps),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = c.dn
                    )
                    Text(str(R.string.total, formatBytes(traffic.totalDownBytes)), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgFaint)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Rounded.ArrowUpward, null, tint = c.up, modifier = Modifier.size(14.dp))
                        Text(str(R.string.upload), fontSize = 12.sp, color = c.fgDim, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = formatSpeed(traffic.upSpeedBps),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = c.up
                    )
                    Text(str(R.string.total, formatBytes(traffic.totalUpBytes)), fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.fgFaint)
                }
            }

            TrafficSparkline(
                downHistory = traffic.downHistory,
                upHistory = traffic.upHistory
            )
        }

        // Runtime Summary
        ConduitCard {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str(R.string.nodes_imported), fontSize = 12.sp, color = c.fgDim)
                Text("${servers.size}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = c.fg)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}
