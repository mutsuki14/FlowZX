package com.flowzx.android.data

import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.model.SubscriptionUserInfo
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionUpdatesTest {
    private val original = SubscriptionItem(
        id = "s", name = "Test", url = "https://a.test/sub", nodeCount = 1,
        lastUpdated = 10, userInfo = SubscriptionUserInfo(total = 123)
    )
    private fun node(name: String) = ServerNode(
        name = name, protocol = "trojan", address = "$name.test", port = 443,
        subscriptionId = original.id, rawUri = "trojan://pw@$name.test:443#$name"
    )
    private val old = node("HK").copy(pinned = true)
    private val subscriptions = MutableStateFlow(listOf(original))
    private val servers = MutableStateFlow(listOf(old))
    private val requests = mutableListOf<SubscriptionItem>()
    private var onDownload: (SubscriptionItem) -> List<ServerNode> = { listOf(node("HK"), node("JP")) }
    private val updates = SubscriptionUpdates(subscriptions, servers) { sub ->
        requests += sub
        onDownload(sub) to null
    }

    @Test
    fun failedEditDoesNotChangeSubscriptionOrNodes() {
        val draft = original.copy(name = "Edited", include = "no match")
        assertThrows(IllegalStateException::class.java) { updates.save(original, draft) }
        onDownload = { error("offline") }
        assertThrows(IllegalStateException::class.java) { updates.save(original, draft.copy(url = "https://b.test/sub")) }
        assertEquals(listOf(original), subscriptions.value)
        assertEquals(listOf(old), servers.value)
    }

    @Test
    fun reloadsWhenSourceChangesAndKeepsIdentity() {
        fun edit(change: SubscriptionItem.() -> SubscriptionItem) {
            val current = subscriptions.value.single()
            updates.save(current, current.change())
        }
        edit { copy(userAgent = "new") }
        assertEquals("new", requests.single().userAgent)
        assertEquals(2, subscriptions.value.single().nodeCount)
        assertEquals(original.userInfo, subscriptions.value.single().userInfo)
        edit { copy(include = "HK") }
        assertEquals(old, servers.value.single())
        edit { copy(exclude = "JP") }
        assertEquals(3, requests.size)
        edit { copy(url = "https://b.test/sub") }
        assertEquals(4, requests.size)
        assertNull(subscriptions.value.single().userInfo)
    }

    @Test
    fun renameUsesLatestMetadataWithoutDownloading() {
        updates.refresh(original.id)
        val latest = subscriptions.value.single()
        updates.save(original, original.copy(name = "Renamed"))
        assertEquals(1, requests.size)
        assertEquals(latest.copy(name = "Renamed"), subscriptions.value.single())
    }

    // 在下载回调里插入操作，模拟旧请求最后才返回，不靠线程时间差。
    @Test
    fun lateRefreshCannotUndoFilterChange() {
        onDownload = { sub ->
            if (sub.include.isEmpty()) updates.save(original, original.copy(include = "JP"))
            listOf(node("HK"), node("JP"))
        }
        assertThrows(IllegalStateException::class.java) { updates.refresh(original.id) }
        assertEquals("JP", subscriptions.value.single().include)
        assertEquals("JP", servers.value.single().name)
    }

    @Test
    fun latestRefreshWinsAndDeletedSubscriptionsStayDeleted() {
        onDownload = {
            onDownload = { listOf(node("new")) }
            updates.refresh(original.id)
            listOf(node("stale"))
        }
        assertThrows(IllegalStateException::class.java) { updates.refresh(original.id) }
        assertEquals("new", servers.value.single().name)
        onDownload = {
            updates.delete(original.id)
            listOf(node("stale"))
        }
        assertThrows(IllegalStateException::class.java) {
            updates.save(original, original.copy(userAgent = "new"))
        }
        assertTrue(subscriptions.value.isEmpty())
        assertTrue(servers.value.isEmpty())
    }

    @Test
    fun staleEditCannotReplaceAnAlreadySavedEdit() {
        onDownload = { sub ->
            if (sub.include == "HK") updates.save(original, original.copy(include = "JP"))
            listOf(node("HK"), node("JP"))
        }
        assertThrows(IllegalStateException::class.java) {
            updates.save(original, original.copy(include = "HK"))
        }
        assertEquals("JP", subscriptions.value.single().include)
        assertEquals("JP", servers.value.single().name)
    }

    @Test
    fun duplicateUrlIsRejectedForAddsAndEdits() {
        val other = original.copy(id = "other", url = "https://b.test/sub")
        subscriptions.value += other
        assertThrows(IllegalStateException::class.java) { updates.save(null, original.copy(id = "new")) }
        assertThrows(IllegalStateException::class.java) { updates.save(original, original.copy(url = other.url)) }
        assertTrue(requests.isEmpty())
        assertEquals(listOf(original, other), subscriptions.value)
    }
}
