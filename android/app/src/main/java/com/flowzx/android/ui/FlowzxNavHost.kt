package com.flowzx.android.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.i18n.str
import com.flowzx.android.ui.screens.HomeScreen
import com.flowzx.android.ui.screens.LogsScreen
import com.flowzx.android.ui.screens.RulesScreen
import com.flowzx.android.ui.screens.ServersScreen
import com.flowzx.android.ui.screens.SettingsScreen
import com.flowzx.android.ui.theme.LocalConduitColors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

private enum class FlowzxTab(val route: String, @StringRes private val labelRes: Int, val icon: ImageVector) {
    HOME("home", R.string.tab_home, Icons.Rounded.Home),
    SERVERS("servers", R.string.tab_nodes, Icons.Rounded.Dns),
    RULES("rules", R.string.tab_rules, Icons.Rounded.Route),
    LOGS("logs", R.string.tab_logs, Icons.Rounded.Terminal),
    SETTINGS("settings", R.string.tab_settings, Icons.Rounded.Settings);

    val label: String get() = str(labelRes)
}

@Composable
fun FlowzxNavHost(
    repository: FlowzxRepository,
    onToggleVpn: () -> Unit
) {
    val navController = rememberNavController()
    val c = LocalConduitColors.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(repository) {
        repository.notices.collectLatest { n -> // 新消息直接替换旧消息，不排队
            val result = snackbar.showSnackbar(
                n.message, n.actionLabel, withDismissAction = false,
                duration = if (n.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) n.action()
        }
    }

    val pendingImport by repository.pendingImport.collectAsState()
    LaunchedEffect(pendingImport) {
        if (pendingImport == null) return@LaunchedEffect
        // 冷启动时 NavHost 尚未设置导航图，直接跳转会崩溃；等首个页面就绪
        val current = navController.currentBackStackEntryFlow.first()
        if (current.destination.route != FlowzxTab.SERVERS.route) {
            navController.navigate(FlowzxTab.SERVERS.route) { launchSingleTop = true }
        }
    }

    Scaffold(
        containerColor = c.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                HorizontalDivider(color = c.hair)
                NavigationBar(
                    containerColor = c.surface,
                    contentColor = c.fg
                ) {
                    FlowzxTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.12f else 1.0f,
                            label = "nav_icon_scale"
                        )
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    tab.icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.scale(iconScale)
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.flowHi,
                                selectedTextColor = c.flowHi,
                                indicatorColor = c.flowWeak,
                                unselectedIconColor = c.fgFaint,
                                unselectedTextColor = c.fgFaint
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = FlowzxTab.HOME.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(FlowzxTab.HOME.route) {
                HomeScreen(
                    repository = repository,
                    onToggleVpn = onToggleVpn,
                    onNavigateServers = {
                        navController.navigate(FlowzxTab.SERVERS.route) {
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable(FlowzxTab.SERVERS.route) { ServersScreen(repository) }
            composable(FlowzxTab.RULES.route) { RulesScreen(repository) }
            composable(FlowzxTab.LOGS.route) { LogsScreen(repository) }
            composable(FlowzxTab.SETTINGS.route) { SettingsScreen(repository) }
        }
    }
}
