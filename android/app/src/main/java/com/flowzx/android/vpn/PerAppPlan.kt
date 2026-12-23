package com.flowzx.android.vpn

import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.PerAppMode
import com.flowzx.android.model.RoutingRule

/** 哪些应用进入 VPN。Android 不允许同时设置允许与排除名单，故二选一：[allowed] 非空时只有名单内应用进入。 */
class PerAppPlan(val allowed: Set<String>, val disallowed: Set<String>) {
    companion object {
        fun of(settings: AppSettings, rules: List<RoutingRule>, self: String, installed: (String) -> Boolean): PerAppPlan {
            val directApps = rules
                .filter { it.enabled && it.type == "package_name" && it.action == "direct" }
                .map { it.value.trim() }
            val picked = settings.perAppPackages.filter { it != self && installed(it) }
            if (settings.perAppProxyEnabled && settings.perAppMode == PerAppMode.ONLY) {
                val allowed = picked - directApps.toSet()
                require(allowed.isNotEmpty()) { str(R.string.err_per_app) }
                return PerAppPlan(allowed.toSet(), emptySet())
            }
            val bypass = if (settings.perAppProxyEnabled) picked else emptyList()
            return PerAppPlan(emptySet(), (bypass + directApps.filter(installed) + self).toSet())
        }
    }
}
