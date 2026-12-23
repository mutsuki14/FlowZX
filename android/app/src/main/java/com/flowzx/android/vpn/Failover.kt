package com.flowzx.android.vpn

import com.flowzx.android.R
import com.flowzx.android.data.FlowzxRepository
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.ServerNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay

/**
 * 当前节点失效时自动换到可用节点。只改「选中的节点」，由 VPN 服务的变更监听完成实际切换。
 * 探测在独立进程里直连节点进行，不受分流规则影响。
 */
class Failover(
    private val repo: FlowzxRepository,
    /** 探测是不可取消的阻塞调用，放在服务的作用域里，断开或重连时不必等它结束。 */
    private val probeScope: CoroutineScope,
    /** 熄屏或没有网络时为 false，不检查。 */
    private val canCheck: () -> Boolean
) {
    suspend fun run() {
        while (true) {
            delay(CHECK_INTERVAL_MS)
            val current = target() ?: continue
            if (isAlive(current)) continue
            repo.appendLog("WARN", str(R.string.failover_searching, current.name, ATTEMPTS))
            val best = findUsable(current)
            if (target()?.id != current.id) continue // 期间用户已改选、断开或关闭此功能
            if (best == null) {
                // 全部不通多半是网络本身的问题，换节点无用
                repo.appendLog("WARN", str(R.string.failover_none))
                delay(BACKOFF_MS)
            } else if (repo.selectServer(best.id)) {
                repo.appendLog("INFO", str(R.string.failover_switched_log, current.name, best.name))
                repo.notify(str(R.string.failover_switched, current.name, best.name))
            }
        }
    }

    /** 需要看护的节点；不满足条件返回 null。 */
    private fun target(): ServerNode? {
        val s = repo.settings.value
        if (!s.autoFailover || s.proxyMode == ProxyMode.DIRECT) return null
        // 有错误说明新设置未生效、仍在用旧连接，此时选中的节点不是实际使用的节点
        if (repo.connectionState.value != ConnectionState.CONNECTED || repo.connectionError.value != null) return null
        if (!canCheck()) return null
        return repo.servers.value.find { it.id == repo.selectedServerId.value }
    }

    private suspend fun isAlive(node: ServerNode): Boolean {
        repeat(ATTEMPTS) { i ->
            if (i > 0) delay(RETRY_DELAY_MS)
            if (probe(node) != null) return true
            if (!canCheck()) return true // 探测期间断网，不算节点失效
        }
        return false
    }

    private suspend fun findUsable(current: ServerNode): ServerNode? {
        for (batch in candidates(repo.servers.value, current.id).chunked(BATCH)) {
            val results = batch.map { n -> probeScope.async { repo.probe(n)?.let { n to it } } }.awaitAll()
            results.filterNotNull().minByOrNull { it.second }?.let { return it.first }
            if (!canCheck()) return null
        }
        return null
    }

    private suspend fun probe(node: ServerNode): Int? = probeScope.async { repo.probe(node) }.await()

    companion object {
        private const val CHECK_INTERVAL_MS = 60_000L
        private const val RETRY_DELAY_MS = 4_000L
        private const val BACKOFF_MS = 5 * 60_000L
        private const val ATTEMPTS = 3
        private const val BATCH = 6
        private const val MAX_CANDIDATES = 36

        /** 置顶的优先，其次是上次测速最快的；上次测速失败的排最后。 */
        fun candidates(servers: List<ServerNode>, currentId: String): List<ServerNode> = servers
            .filter { it.id != currentId && OutboundBuilder.problem(it) == null }
            .sortedWith(
                compareByDescending<ServerNode> { it.pinned }.thenBy {
                    when (val ms = it.latencyMs) {
                        null -> Int.MAX_VALUE - 1
                        ServerNode.LATENCY_FAILED -> Int.MAX_VALUE
                        else -> ms
                    }
                }
            )
            .take(MAX_CANDIDATES)
    }
}
