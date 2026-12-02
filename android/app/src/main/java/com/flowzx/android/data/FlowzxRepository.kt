package com.flowzx.android.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.LogEntry
import com.flowzx.android.model.PreferredCore
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.model.SubscriptionUserInfo
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.model.TrafficStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private val Context.dataStore by preferencesDataStore(name = "flowzx_store")

class FlowzxRepository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val logSeq = AtomicLong(1L)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val KEY_SERVERS = stringPreferencesKey("servers")
    private val KEY_SUBS = stringPreferencesKey("subscriptions")
    private val KEY_RULES = stringPreferencesKey("rules")
    private val KEY_SETTINGS = stringPreferencesKey("settings")
    private val KEY_SELECTED_ID = stringPreferencesKey("selected_server_id")

    private val _servers = MutableStateFlow<List<ServerNode>>(emptyList())
    val servers: StateFlow<List<ServerNode>> = _servers.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<SubscriptionItem>>(emptyList())
    val subscriptions: StateFlow<List<SubscriptionItem>> = _subscriptions.asStateFlow()

    private val _selectedServerId = MutableStateFlow<String?>(null)
    val selectedServerId: StateFlow<String?> = _selectedServerId.asStateFlow()

    private val _rules = MutableStateFlow<List<RoutingRule>>(defaultRules())
    val rules: StateFlow<List<RoutingRule>> = _rules.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _traffic = MutableStateFlow(TrafficStats())
    val traffic: StateFlow<TrafficStats> = _traffic.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    init {
        appendLog("INFO", "FlowZX Android initialized (sing-box + Xray dual-core ready)")
        scope.launch { loadPersisted() }
    }

    private suspend fun loadPersisted() {
        val prefs = context.dataStore.data.first()
        prefs[KEY_SERVERS]?.let { raw ->
            runCatching { _servers.value = json.decodeFromString(raw) }
        }
        prefs[KEY_SUBS]?.let { raw ->
            runCatching { _subscriptions.value = json.decodeFromString(raw) }
        }
        prefs[KEY_RULES]?.let { raw ->
            runCatching { _rules.value = json.decodeFromString(raw) }
        }
        prefs[KEY_SETTINGS]?.let { raw ->
            runCatching { _settings.value = json.decodeFromString(raw) }
        }
        _selectedServerId.value = prefs[KEY_SELECTED_ID] ?: _servers.value.firstOrNull()?.id
    }

    private fun persist() {
        scope.launch {
            context.dataStore.edit { prefs ->
                prefs[KEY_SERVERS] = json.encodeToString(_servers.value)
                prefs[KEY_SUBS] = json.encodeToString(_subscriptions.value)
                prefs[KEY_RULES] = json.encodeToString(_rules.value)
                prefs[KEY_SETTINGS] = json.encodeToString(_settings.value)
                _selectedServerId.value?.let { prefs[KEY_SELECTED_ID] = it }
            }
        }
    }

    fun selectServer(serverId: String) {
        _selectedServerId.value = serverId
        val node = _servers.value.find { it.id == serverId }
        if (node != null) {
            appendLog("INFO", "Selected node: ${node.name} [${node.effectiveCore().label}]")
        }
        persist()
    }

    fun setProxyMode(mode: ProxyMode) {
        _settings.value = _settings.value.copy(proxyMode = mode)
        appendLog("INFO", "Proxy mode switched to ${mode.label}")
        persist()
    }

    fun setThemeMode(themeMode: ThemeMode) {
        _settings.value = _settings.value.copy(themeMode = themeMode)
        persist()
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _settings.value = transform(_settings.value)
        persist()
    }

    fun setConnectionState(state: ConnectionState) {
        _connectionState.value = state
    }

    fun updateTraffic(stats: TrafficStats) {
        _traffic.value = stats
    }

    fun appendLog(level: String, message: String) {
        val entry = LogEntry(
            id = logSeq.getAndIncrement(),
            timestamp = timeFmt.format(Date()),
            level = level,
            message = message
        )
        _logs.value = (_logs.value + entry).takeLast(300)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    suspend fun addSubscription(
        name: String,
        url: String,
        preferredCore: PreferredCore,
        userAgent: String
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = SubscriptionItem(
                name = name.trim(),
                url = url.trim(),
                preferredCore = preferredCore,
                userAgent = userAgent.trim()
            )
            val (nodes, userInfo) = fetchSubscriptionNodes(sub)
            val savedSub = sub.copy(
                nodeCount = nodes.size,
                lastUpdated = System.currentTimeMillis(),
                userInfo = userInfo
            )
            _subscriptions.value = _subscriptions.value + savedSub
            _servers.value = _servers.value + nodes
            if (_selectedServerId.value == null && nodes.isNotEmpty()) {
                _selectedServerId.value = nodes.first().id
            }
            appendLog(
                "INFO",
                "Subscription '${savedSub.name}' added: ${nodes.size} nodes (preferred=${preferredCore.label})"
            )
            persist()
            nodes.size
        }
    }

    suspend fun refreshSubscription(subId: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = _subscriptions.value.find { it.id == subId } ?: error("Subscription not found")
            val (nodes, userInfo) = fetchSubscriptionNodes(sub)
            val others = _servers.value.filterNot { it.subscriptionId == subId }
            _servers.value = others + nodes
            _subscriptions.value = _subscriptions.value.map {
                if (it.id == subId) it.copy(
                    nodeCount = nodes.size,
                    lastUpdated = System.currentTimeMillis(),
                    userInfo = userInfo ?: it.userInfo
                ) else it
            }
            if (_servers.value.none { it.id == _selectedServerId.value }) {
                _selectedServerId.value = _servers.value.firstOrNull()?.id
            }
            appendLog("INFO", "Refreshed '${sub.name}': ${nodes.size} nodes")
            persist()
            nodes.size
        }
    }

    suspend fun refreshAllSubscriptions(): Int = withContext(Dispatchers.IO) {
        var total = 0
        for (sub in _subscriptions.value) {
            refreshSubscription(sub.id).onSuccess { total += it }
        }
        total
    }

    fun updateSubscription(
        subId: String,
        name: String,
        url: String,
        preferredCore: PreferredCore,
        userAgent: String
    ) {
        val prev = _subscriptions.value.find { it.id == subId } ?: return
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == subId) it.copy(
                name = name.trim(),
                url = url.trim(),
                preferredCore = preferredCore,
                userAgent = userAgent.trim()
            ) else it
        }
        if (prev.preferredCore != preferredCore) {
            val wantXray = preferredCore == PreferredCore.XRAY
            _servers.value = _servers.value.map { node ->
                if (node.subscriptionId != subId) node
                else if (wantXray && node.canUseXrayCore()) node.copy(useXrayCore = true)
                else if (!wantXray) node.copy(useXrayCore = false)
                else node
            }
        }
        appendLog("INFO", "Updated subscription '$name' (preferred=${preferredCore.label})")
        persist()
    }

    fun deleteSubscription(subId: String) {
        _subscriptions.value = _subscriptions.value.filterNot { it.id == subId }
        _servers.value = _servers.value.filterNot { it.subscriptionId == subId }
        if (_servers.value.none { it.id == _selectedServerId.value }) {
            _selectedServerId.value = _servers.value.firstOrNull()?.id
        }
        appendLog("INFO", "Deleted subscription $subId")
        persist()
    }

    fun importBatchUris(text: String): Int {
        val nodes = ProtocolParser.parseBatchUris(text)
        if (nodes.isEmpty()) return 0
        _servers.value = _servers.value + nodes
        if (_selectedServerId.value == null) _selectedServerId.value = nodes.first().id
        appendLog("INFO", "Imported ${nodes.size} nodes from share URIs")
        persist()
        return nodes.size
    }

    fun togglePinServer(serverId: String) {
        _servers.value = _servers.value.map {
            if (it.id == serverId) it.copy(pinned = !it.pinned) else it
        }
        persist()
    }

    fun renameServer(serverId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        _servers.value = _servers.value.map {
            if (it.id == serverId) it.copy(name = trimmed) else it
        }
        persist()
    }

    fun toggleServerCore(serverId: String) {
        _servers.value = _servers.value.map { node ->
            if (node.id == serverId && node.canUseXrayCore()) {
                node.copy(useXrayCore = !node.useXrayCore)
            } else node
        }
        persist()
    }

    fun selectFastestServer(): ServerNode? {
        val fastest = _servers.value
            .filter { it.latencyMs != null && it.latencyMs > 0 }
            .minByOrNull { it.latencyMs!! } ?: return null
        selectServer(fastest.id)
        return fastest
    }

    fun clearUnreachableServers(): Int {
        val before = _servers.value.size
        _servers.value = _servers.value.filter { it.latencyMs != null && it.latencyMs > 0 }
        val removed = before - _servers.value.size
        if (removed > 0) {
            if (_servers.value.none { it.id == _selectedServerId.value }) {
                _selectedServerId.value = _servers.value.firstOrNull()?.id
            }
            appendLog("INFO", "Cleared $removed unreachable nodes")
            persist()
        }
        return removed
    }

    fun deleteServer(serverId: String) {
        _servers.value = _servers.value.filterNot { it.id == serverId }
        if (_selectedServerId.value == serverId) {
            _selectedServerId.value = _servers.value.firstOrNull()?.id
        }
        persist()
    }

    suspend fun loadSettingsBlocking(): AppSettings {
        val prefs = context.dataStore.data.first()
        return prefs[KEY_SETTINGS]?.let { raw ->
            runCatching { json.decodeFromString<AppSettings>(raw) }.getOrNull()
        } ?: _settings.value
    }

    fun toggleRule(ruleId: String) {
        _rules.value = _rules.value.map { if (it.id == ruleId) it.copy(enabled = !it.enabled) else it }
        persist()
    }

    fun addRule(
        type: String,
        value: String,
        action: String,
        targetServerId: String? = null,
        note: String = ""
    ) {
        val rule = RoutingRule(
            type = type,
            value = value.trim(),
            action = action,
            targetServerId = if (action == "node") targetServerId else null,
            note = note.trim()
        )
        _rules.value = listOf(rule) + _rules.value
        appendLog("INFO", "Added rule: $type:${rule.value} -> $action")
        persist()
    }

    fun updateRule(updated: RoutingRule) {
        _rules.value = _rules.value.map { if (it.id == updated.id) updated else it }
        appendLog("INFO", "Updated rule: ${updated.type}:${updated.value} -> ${updated.action}")
        persist()
    }

    fun deleteRule(ruleId: String) {
        _rules.value = _rules.value.filterNot { it.id == ruleId }
        persist()
    }

    fun moveRule(ruleId: String, delta: Int) {
        val list = _rules.value.toMutableList()
        val idx = list.indexOfFirst { it.id == ruleId }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return
        val item = list.removeAt(idx)
        list.add(target, item)
        _rules.value = list
        persist()
    }

    fun addPresetRules(presets: List<RoutingRule>): Int {
        val existingKeys = _rules.value.map { "${it.type}:${it.value.lowercase()}" }.toSet()
        val toAdd = presets.filter { "${it.type}:${it.value.lowercase()}" !in existingKeys }
        if (toAdd.isNotEmpty()) {
            _rules.value = toAdd + _rules.value
            appendLog("INFO", "Added ${toAdd.size} preset rules")
            persist()
        }
        return toAdd.size
    }

    /**
     * Evaluate top-down rule match for a given domain, IP, or Android package name.
     * Returns matched RoutingRule or null (falls back to finalRoute).
     */
    fun matchRule(query: String): RoutingRule? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        for (rule in _rules.value) {
            if (!rule.enabled) continue
            val v = rule.value.trim().lowercase()
            val hit = when (rule.type) {
                "domain" -> q == v
                "domain_suffix" -> q == v || q.endsWith(".$v")
                "domain_keyword" -> q.contains(v)
                "domain_regex" -> runCatching { Regex(rule.value, RegexOption.IGNORE_CASE).containsMatchIn(query) }.getOrDefault(false)
                "ip_cidr" -> q == v.substringBefore("/") || q.startsWith(v.substringBefore("/").substringBeforeLast(".") + ".")
                "package_name" -> q == v
                "geosite" -> (v == "cn" && (q.endsWith(".cn") || q.contains("baidu") || q.contains("qq.com") || q.contains("taobao"))) ||
                    (v == "openai" && (q.contains("openai") || q.contains("chatgpt"))) ||
                    (v == "youtube" && (q.contains("youtube") || q.contains("googlevideo"))) ||
                    (v == "category-ads-all" && (q.contains("ads.") || q.contains("doubleclick")))
                "geoip" -> (v == "private" && (q.startsWith("192.168.") || q.startsWith("10.") || q.startsWith("127.")))
                else -> false
            }
            if (hit) return rule
        }
        return null
    }

    suspend fun testSingleLatency(serverId: String) = withContext(Dispatchers.IO) {
        val target = _servers.value.find { it.id == serverId } ?: return@withContext
        val ms = measureTcpPing(target.address, target.port)
        _servers.value = _servers.value.map { if (it.id == serverId) it.copy(latencyMs = ms) else it }
        persist()
    }

    suspend fun testAllLatencies(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) =
        withContext(Dispatchers.IO) {
            val list = _servers.value
            val total = list.size
            if (total == 0) return@withContext
            appendLog("INFO", "Testing TCP latency concurrently for $total nodes...")
            val sem = Semaphore(12)
            val doneCount = AtomicInteger(0)
            val updated = coroutineScope {
                list.map { node ->
                    async {
                        val ms = sem.withPermit { measureTcpPing(node.address, node.port) }
                        onProgress(doneCount.incrementAndGet(), total)
                        node.copy(latencyMs = ms)
                    }
                }.awaitAll()
            }
            _servers.value = updated
            persist()
            appendLog("INFO", "Latency test finished ($total nodes)")
        }

    private fun measureTcpPing(host: String, port: Int): Int? {
        return runCatching {
            val start = System.currentTimeMillis()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 2500)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        }.getOrNull()
    }

    private fun parseUserInfoHeader(header: String?): SubscriptionUserInfo? {
        if (header.isNullOrBlank()) return null
        val map = mutableMapOf<String, Long>()
        header.split(";").forEach { part ->
            val kv = part.trim().split("=")
            if (kv.size == 2) {
                kv[1].trim().toLongOrNull()?.let { map[kv[0].trim().lowercase()] = it }
            }
        }
        if (map.isEmpty()) return null
        return SubscriptionUserInfo(
            upload = map["upload"] ?: 0L,
            download = map["download"] ?: 0L,
            total = map["total"] ?: 0L,
            expire = map["expire"] ?: 0L
        )
    }

    private fun fetchSubscriptionNodes(sub: SubscriptionItem): Pair<List<ServerNode>, SubscriptionUserInfo?> {
        val ua = sub.userAgent.ifBlank { _settings.value.defaultUserAgent.ifBlank { "FlowZX-Android/4.8.0" } }
        val conn = (URL(sub.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", ua)
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val userInfo = parseUserInfoHeader(conn.getHeaderField("Subscription-UserInfo"))
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val nodes = ProtocolParser.parseSubscriptionPayload(body, sub.id, sub.preferredCore)
            nodes to userInfo
        } finally {
            conn.disconnect()
        }
    }

    private fun defaultRules(): List<RoutingRule> = listOf(
        RoutingRule(type = "geosite", value = "cn", action = "direct"),
        RoutingRule(type = "geoip", value = "cn", action = "direct"),
        RoutingRule(type = "geoip", value = "private", action = "direct"),
        RoutingRule(type = "geosite", value = "category-ads-all", action = "reject"),
        RoutingRule(type = "geosite", value = "geolocation-!cn", action = "proxy")
    )
}
