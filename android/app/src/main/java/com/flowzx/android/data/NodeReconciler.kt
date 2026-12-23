package com.flowzx.android.data

import com.flowzx.android.model.ServerNode

/** 刷新订阅时把新节点对应回旧节点，沿用 ID（选中项、「指定节点」规则都靠它）、置顶、自定义名称与测速结果。 */
object NodeReconciler {
    private fun origin(n: ServerNode) = n.originName.ifBlank { n.name }
    private fun link(n: ServerNode) = if (n.protocol == "vmess") n.rawUri else n.rawUri.substringBefore('#')

    /** 由严到宽依次匹配；每个旧节点只能被认领一次。 */
    private val keys: List<(ServerNode) -> String> = listOf(
        { "${link(it)}\n${origin(it)}" },
        { link(it) },
        { "${it.protocol}|${it.address}|${it.port}|${origin(it)}" },
        { "${it.protocol}|${origin(it)}" }
    )

    fun reconcile(old: List<ServerNode>, incoming: List<ServerNode>): List<ServerNode> {
        val result = incoming.toMutableList()
        val pendingNew = incoming.indices.toMutableSet()
        val free = old.toMutableList()
        for (key in keys) {
            if (free.isEmpty() || pendingNew.isEmpty()) break
            val pool = free.groupByTo(HashMap(), key).mapValues { ArrayDeque(it.value) }
            val claimed = HashSet<String>()
            for (i in pendingNew.toList()) {
                val prev = pool[key(incoming[i])]?.removeFirstOrNull() ?: continue
                claimed += prev.id
                pendingNew -= i
                result[i] = incoming[i].copy(
                    id = prev.id,
                    pinned = prev.pinned,
                    latencyMs = prev.latencyMs,
                    customName = prev.customName,
                    name = if (prev.customName) prev.name else incoming[i].name
                )
            }
            free.removeAll { it.id in claimed }
        }
        return result
    }
}
