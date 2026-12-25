package com.flowzx.android.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flowzx.android.R
import com.flowzx.android.i18n.str
import com.flowzx.android.model.AppSettings
import com.flowzx.android.model.ConnectionState
import com.flowzx.android.model.LogEntry
import com.flowzx.android.model.ProxyMode
import com.flowzx.android.model.RoutingRule
import com.flowzx.android.model.ServerNode
import com.flowzx.android.model.SubProxyPolicy
import com.flowzx.android.model.SubscriptionItem
import com.flowzx.android.model.SubscriptionUserInfo
import com.flowzx.android.model.ThemeMode
import com.flowzx.android.model.TrafficStats
import com.flowzx.android.model.UiNotice
import com.flowzx.android.vpn.DelayProbe
import com.flowzx.android.vpn.OutboundBuilder
import com.flowzx.android.vpn.RuleValidator
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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

    // 必须声明在 init 之前：init 启动的协程会用到它
    private val loaded = CompletableDeferred<Unit>()

    init {
        appendLog("INFO", "FlowZX Android initialized (Xray core)")
        scope.launch {
            try {
                loadPersisted()
            } catch (e: Exception) {
                appendLog("ERROR", str(R.string.load_failed, e.message))
            } finally {
                loaded.complete(Unit)
            }
            SubscriptionUpdateWorker.schedule(context, _settings.value.autoUpdateHours)
        }
    }

    /** 本地数据读完前，节点 / 设置都还是默认值；后台入口（开机自启、磁贴、定时更新）必须先等它。 */
    suspend fun awaitLoaded() = loaded.await()

    private suspend fun loadPersisted() {
        val prefs = context.dataStore.data.first()
        prefs[KEY_SERVERS]?.let { raw ->
            runCatching { _servers.value = json.decodeFromString<List<ServerNode>>(raw).map(::withOrigin) }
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

    /** 旧版本没有记录订阅原名：从链接补出，并据此识别用户重命名过的节点。 */
    private fun withOrigin(n: ServerNode): ServerNode {
        if (n.originName.isNotEmpty()) return n
        val origin = ProtocolParser.parseUri(n.rawUri)?.name ?: return n
        return n.copy(originName = origin, customName = n.name != origin)
    }

    private fun persist() {
        scope.launch {
            loaded.await()
            context.dataStore.edit { prefs ->
                prefs[KEY_SERVERS] = json.encodeToString(_servers.value)
                prefs[KEY_SUBS] = json.encodeToString(_subscriptions.value)
                prefs[KEY_RULES] = json.encodeToString(_rules.value)
                prefs[KEY_SETTINGS] = json.encodeToString(_settings.value)
                _selectedServerId.value?.let { prefs[KEY_SELECTED_ID] = it }
            }
        }
    }

    /** 扫码、分享或外部链接带来的待确认内容。 */
    private val _pendingImport = MutableStateFlow<ImportPayload?>(null)
    val pendingImport: StateFlow<ImportPayload?> = _pendingImport.asStateFlow()

    fun requestImport(text: String) {
        val payload = ImportPayload.parse(text)
        if (payload == null) notify(str(R.string.import_unrecognized)) else _pendingImport.value = payload
    }

    fun consumeImport() {
        _pendingImport.value = null
    }

    private val _notices = MutableSharedFlow<UiNotice>(extraBufferCapacity = 8)
    /** 一次性的操作反馈，由界面以 Snackbar 展示。 */
    val notices: SharedFlow<UiNotice> = _notices.asSharedFlow()

    fun notify(message: String, actionLabel: String? = null, action: () -> Unit = {}) {
        _notices.tryEmit(UiNotice(message, actionLabel, action))
    }

    /** 不支持的节点不允许选中，避免界面显示的节点与实际使用的不一致。 */
    fun selectServer(serverId: String): Boolean {
        val node = _servers.value.find { it.id == serverId } ?: return false
        OutboundBuilder.problem(node)?.let {
            notify(str(R.string.node_unusable, node.name, it))
            return false
        }
        _selectedServerId.value = serverId
        appendLog("INFO", "Selected node: ${node.name}")
        persist()
        return true
    }

    /** 选中的节点已不存在时改选第一个可用节点。 */
    private fun ensureSelection() {
        val list = _servers.value
        if (list.any { it.id == _selectedServerId.value }) return
        _selectedServerId.value = (list.firstOrNull { OutboundBuilder.problem(it) == null } ?: list.firstOrNull())?.id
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
        val before = _settings.value
        _settings.update(transform)
        persist()
        if (_settings.value.autoUpdateHours != before.autoUpdateHours) {
            SubscriptionUpdateWorker.schedule(context, _settings.value.autoUpdateHours)
        }
    }

    private val _connectionError = MutableStateFlow<String?>(null)
    val connectionError: StateFlow<String?> = _connectionError.asStateFlow()

    fun setConnectionState(state: ConnectionState, error: String? = null) {
        _connectionError.value = error
        _connectionState.value = state
    }

    /** VPN 实际正在使用的节点；未连接为 null。切换失败而沿用旧连接时，它与选中的节点不同。 */
    private val _activeNodeName = MutableStateFlow<String?>(null)
    val activeNodeName: StateFlow<String?> = _activeNodeName.asStateFlow()

    fun setActiveNodeName(name: String?) {
        _activeNodeName.value = name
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
        _logs.update { (it + entry).takeLast(300) }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    suspend fun addSubscription(
        name: String,
        url: String,
        userAgent: String,
        include: String = "",
        exclude: String = ""
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            _subscriptions.value.find { it.url == url.trim() }?.let { error(str(R.string.sub_duplicate, it.name)) }
            val sub = SubscriptionItem(
                name = name.trim(),
                url = url.trim(),
                userAgent = userAgent.trim(),
                include = include.trim(),
                exclude = exclude.trim()
            )
            val (nodes, userInfo) = fetchSubscriptionNodes(sub)
            val savedSub = sub.copy(
                nodeCount = nodes.size,
                lastUpdated = System.currentTimeMillis(),
                userInfo = userInfo
            )
            _subscriptions.update { it + savedSub }
            _servers.update { it + nodes }
            ensureSelection()
            appendLog(
                "INFO",
                "Subscription '${savedSub.name}' added: ${nodes.size} nodes"
            )
            persist()
            nodes.size
        }
    }

    suspend fun refreshSubscription(subId: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val sub = _subscriptions.value.find { it.id == subId } ?: error("Subscription not found")
            val (nodes, userInfo) = fetchSubscriptionNodes(sub)
            if (_subscriptions.value.none { it.id == subId }) error(str(R.string.sub_deleted))
            _servers.update { current ->
                val (old, others) = current.partition { it.subscriptionId == subId }
                others + NodeReconciler.reconcile(old, nodes)
            }
            _subscriptions.value = _subscriptions.value.map {
                if (it.id == subId) it.copy(
                    nodeCount = nodes.size,
                    lastUpdated = System.currentTimeMillis(),
                    userInfo = userInfo ?: it.userInfo
                ) else it
            }
            ensureSelection()
            appendLog("INFO", "Refreshed '${sub.name}': ${nodes.size} nodes")
            persist()
            nodes.size
        }.onFailure { appendLog("WARN", str(R.string.sub_update_failed_log, it.message)) }
    }

    /** 逐个刷新，返回失败的订阅名称。 */
    suspend fun refreshAllSubscriptions(): List<String> =
        _subscriptions.value.filter { refreshSubscription(it.id).isFailure }.map { it.name }

    /** 返回是否需要重新拉取（地址或过滤条件变了）。 */
    fun updateSubscription(
        subId: String,
        name: String,
        url: String,
        userAgent: String,
        include: String,
        exclude: String
    ): Boolean {
        val old = _subscriptions.value.find { it.id == subId } ?: return false
        _subscriptions.value = _subscriptions.value.map {
            if (it.id == subId) it.copy(
                name = name.trim(),
                url = url.trim(),
                userAgent = userAgent.trim(),
                include = include.trim(),
                exclude = exclude.trim()
            ) else it
        }
        appendLog("INFO", "Updated subscription '$name'")
        persist()
        return old.url != url.trim() || old.include != include.trim() || old.exclude != exclude.trim()
    }

    fun deleteSubscription(subId: String) {
        _subscriptions.value = _subscriptions.value.filterNot { it.id == subId }
        _servers.value = _servers.value.filterNot { it.subscriptionId == subId }
        ensureSelection()
        appendLog("INFO", "Deleted subscription $subId")
        persist()
    }

    fun importBatchUris(text: String): Int {
        val nodes = ProtocolParser.parseBatchUris(text)
        if (nodes.isEmpty()) return 0
        _servers.value = _servers.value + nodes
        ensureSelection()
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
            if (it.id == serverId) it.copy(name = trimmed, customName = true) else it
        }
        persist()
    }

    fun selectFastestServer(): ServerNode? {
        val fastest = _servers.value
            .filter { it.latencyMs != null && it.latencyMs > 0 && OutboundBuilder.problem(it) == null }
            .minByOrNull { it.latencyMs!! } ?: return null
        selectServer(fastest.id)
        return fastest
    }

    fun clearUnreachableServers(): Int {
        val before = _servers.value.size
        // 只清理明确测速失败的节点；没测过的保留
        _servers.update { list -> list.filter { it.latencyMs != ServerNode.LATENCY_FAILED } }
        val removed = before - _servers.value.size
        if (removed > 0) {
            ensureSelection()
            appendLog("INFO", "Cleared $removed unreachable nodes")
            persist()
        }
        return removed
    }

    fun deleteServer(serverId: String) {
        val index = _servers.value.indexOfFirst { it.id == serverId }
        if (index < 0) return
        val node = _servers.value[index]
        val wasSelected = _selectedServerId.value == serverId
        _servers.update { list -> list.filterNot { it.id == serverId } }
        ensureSelection()
        persist()
        notify(str(R.string.node_deleted, node.name), str(R.string.undo)) {
            _servers.update { list ->
                if (list.any { it.id == serverId }) list
                else list.toMutableList().apply { add(index.coerceAtMost(size), node) }
            }
            if (wasSelected) _selectedServerId.value = serverId
            persist()
        }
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
        val index = _rules.value.indexOfFirst { it.id == ruleId }
        if (index < 0) return
        val rule = _rules.value[index]
        _rules.update { list -> list.filterNot { it.id == ruleId } }
        persist()
        notify(str(R.string.rule_deleted, rule.value), str(R.string.undo)) {
            _rules.update { list ->
                if (list.any { it.id == ruleId }) list
                else list.toMutableList().apply { add(index.coerceAtMost(size), rule) }
            }
            persist()
        }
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
                "ip_cidr" -> RuleValidator.cidrContains(v, q)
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
        val ms = measure(target) ?: return@withContext
        _servers.update { list -> list.map { if (it.id == serverId) it.copy(latencyMs = ms) else it } }
        persist()
    }

    suspend fun testAllLatencies(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }) =
        withContext(Dispatchers.IO) {
            val list = _servers.value
            if (list.isEmpty()) return@withContext
            appendLog("INFO", "Testing URL latency for ${list.size} nodes...")
            val sem = Semaphore(8)
            val doneCount = AtomicInteger(0)
            val results = coroutineScope {
                list.map { node ->
                    async {
                        val ms = sem.withPermit { measure(node) }
                        onProgress(doneCount.incrementAndGet(), list.size)
                        node.id to ms
                    }
                }.awaitAll()
            }.toMap()
            // 按 ID 合并：测速期间节点可能已被刷新、重命名或删除
            _servers.update { current -> current.map { n -> results[n.id]?.let { n.copy(latencyMs = it) } ?: n } }
            persist()
            appendLog("INFO", "Latency test finished (${list.size} nodes)")
        }

    /** 经节点访问测速 URL 的耗时；失败为 LATENCY_FAILED；内核不支持的节点返回 null（不参与测速）。 */
    private fun measure(node: ServerNode): Int? {
        if (OutboundBuilder.problem(node) != null) return null
        return DelayProbe.measure(context, node, _settings.value.speedTestUrl) ?: ServerNode.LATENCY_FAILED
    }

    /** 只探测、不改动节点的测速结果。阻塞调用；不可用返回 null。 */
    fun probe(node: ServerNode): Int? = measure(node)?.takeIf { it != ServerNode.LATENCY_FAILED }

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
        val settings = _settings.value
        val connected = _connectionState.value == ConnectionState.CONNECTED
        // 本应用自身不进 VPN，经代理时走本地混合端口
        val viaVpn = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", settings.mixedPort))
        val (all, userInfo) = when (settings.subProxyPolicy) {
            SubProxyPolicy.DIRECT -> download(sub, Proxy.NO_PROXY)
            SubProxyPolicy.PROXY ->
                if (connected) download(sub, viaVpn) else error(str(R.string.sub_needs_vpn))
            SubProxyPolicy.FOLLOW -> try {
                download(sub, Proxy.NO_PROXY)
            } catch (e: Exception) {
                if (!connected) throw e
                download(sub, viaVpn)
            }
        }
        val nodes = NodeFilter.apply(all, sub.include, sub.exclude) { it.name }
        if (nodes.isEmpty()) error(str(R.string.sub_filter_empty))
        return nodes to userInfo
    }

    private fun download(sub: SubscriptionItem, proxy: Proxy): Pair<List<ServerNode>, SubscriptionUserInfo?> {
        val ua = sub.userAgent.ifBlank { _settings.value.defaultUserAgent.ifBlank { "FlowZX-Android" } }
        val conn = (URL(sub.url).openConnection(proxy) as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", ua)
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val userInfo = parseUserInfoHeader(conn.getHeaderField("Subscription-UserInfo"))
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val nodes = ProtocolParser.parseSubscriptionPayload(body, sub.id)
            if (nodes.isEmpty()) error(str(R.string.sub_no_nodes))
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
