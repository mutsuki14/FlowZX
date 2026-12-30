package com.flowzx.android.data

import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.model.SubscriptionUserInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 下载时不持锁。添加、编辑、刷新和删除共用同一把锁提交，避免旧响应覆盖新设置或复活已删节点。 */
internal class SubscriptionUpdates(
    private val subscriptions: MutableStateFlow<List<SubscriptionItem>>,
    private val servers: MutableStateFlow<List<ServerNode>>,
    private val download: (SubscriptionItem) -> Pair<List<ServerNode>, SubscriptionUserInfo?>
) {
    private val pendingRefresh = mutableMapOf<String, Any>()

    private fun current(id: String) = subscriptions.value.find { it.id == id } ?: error(str(R.string.sub_deleted))

    private fun checkUrl(draft: SubscriptionItem) {
        subscriptions.value.find { it.id != draft.id && it.url == draft.url }?.let {
            error(str(R.string.sub_duplicate, it.name))
        }
    }

    private fun SubscriptionItem.sameSource(other: SubscriptionItem) =
        url == other.url && userAgent == other.userAgent && include == other.include && exclude == other.exclude

    private fun fetch(sub: SubscriptionItem): Pair<List<ServerNode>, SubscriptionUserInfo?> {
        val (all, info) = download(sub)
        val nodes = NodeFilter.apply(all, sub.include, sub.exclude) { it.name }
        if (nodes.isEmpty()) error(str(R.string.sub_filter_empty))
        return nodes to info
    }

    /** original 是打开编辑框时的订阅，新增时为 null。只改名称时保留后台刷新得到的最新统计。 */
    fun save(original: SubscriptionItem?, draft: SubscriptionItem): Int {
        require(original == null || draft.id == original.id)
        val urlChanged = original?.url != draft.url
        if (urlChanged) checkUrl(draft)
        val fetched = if (original == null || !original.sameSource(draft)) fetch(draft) else null
        synchronized(this) {
            val latest = original?.let { old ->
                current(old.id).also {
                    check(it.sameSource(old) && it.name == old.name) { str(R.string.sub_changed) }
                }
            }
            if (urlChanged) checkUrl(draft)
            if (fetched == null) {
                val renamed = checkNotNull(latest).copy(name = draft.name)
                subscriptions.value = subscriptions.value.map { if (it.id == draft.id) renamed else it }
                return renamed.nodeCount
            }
            pendingRefresh.remove(draft.id)
            val (nodes, info) = fetched
            return replace(draft, nodes, info ?: latest?.userInfo?.takeUnless { urlChanged })
        }
    }

    fun refresh(id: String): Int {
        val ticket = Any()
        val sub = synchronized(this) { current(id).also { pendingRefresh[id] = ticket } }
        try {
            val (nodes, info) = fetch(sub)
            synchronized(this) {
                val latest = current(id)
                check(pendingRefresh[id] === ticket) { str(R.string.sub_changed) }
                return replace(latest, nodes, info ?: latest.userInfo)
            }
        } finally {
            synchronized(this) { pendingRefresh.remove(id, ticket) }
        }
    }

    /** 只在锁内调用，按提交时的节点列表保留用户命名、置顶和测速结果。 */
    private fun replace(sub: SubscriptionItem, nodes: List<ServerNode>, info: SubscriptionUserInfo?): Int {
        val saved = sub.copy(nodeCount = nodes.size, lastUpdated = System.currentTimeMillis(), userInfo = info)
        servers.update { list ->
            val (old, others) = list.partition { it.subscriptionId == sub.id }
            others + NodeReconciler.reconcile(old, nodes)
        }
        val list = subscriptions.value
        subscriptions.value = if (list.any { it.id == sub.id }) {
            list.map { if (it.id == sub.id) saved else it }
        } else list + saved
        return nodes.size
    }

    @Synchronized
    fun delete(id: String) {
        pendingRefresh.remove(id)
        subscriptions.value = subscriptions.value.filterNot { it.id == id }
        servers.update { list -> list.filterNot { it.subscriptionId == id } }
    }
}
