package com.flowzx.android.data

/** 扫码、分享、外部链接带来的内容。只负责识别，是否导入由用户在界面上确认。 */
sealed interface ImportPayload {
    data class Subscription(val name: String, val url: String) : ImportPayload
    data class Nodes(val links: String, val count: Int) : ImportPayload

    companion object {
        /** 各客户端通用的「一键导入订阅」链接。 */
        private val INSTALL_SCHEMES = setOf("clash", "clashmeta", "mihomo", "sing-box", "v2rayng", "flowzx")
        private val URL_IN_TEXT = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

        fun parse(raw: String): ImportPayload? {
            val text = raw.trim()
            val scheme = text.substringBefore("://", "").lowercase()
            if (scheme in INSTALL_SCHEMES) {
                val params = text.substringBefore('#').substringAfter('?', "").split('&')
                    .associate { it.substringBefore('=').lowercase() to it.substringAfter('=', "") }
                // 先还原表单编码的空格再解码，名称里真正的加号（%2B）才不会丢
                val name = params["name"]?.let { ShareUri.decode(it.replace('+', ' ')) }?.ifBlank { null }
                    ?: ShareUri.decode(text.substringAfter('#', ""))
                return params["url"]?.let { subscription(ShareUri.decode(it), name) }
            }
            if (scheme == "sub") {
                val body = text.substringAfter("://")
                val url = ShareUri.base64(body.substringBefore('#').substringBefore('?'))?.let { String(it) } ?: return null
                return subscription(url, ShareUri.decode(body.substringAfter('#', "")))
            }
            val nodes = ProtocolParser.parseBatchUris(text)
            if (nodes.isNotEmpty()) return Nodes(text, nodes.size)
            // 从其他应用分享时，网址前后常带有标题文字
            return URL_IN_TEXT.find(text)?.value?.let { subscription(it, "") }
        }

        /** 订阅的分享内容；两端的 FlowZX 与系统相机都能识别。 */
        fun shareLink(name: String, url: String): String =
            "flowzx://install-config?url=${ShareUri.encode(url)}&name=${ShareUri.encode(name)}"

        private fun subscription(url: String, name: String): Subscription? {
            val clean = url.trim()
            if (!ShareUri.isHttpUrl(clean)) return null
            val host = clean.substringAfter("://").substringBefore('/').substringBefore('?').substringAfterLast('@').substringBefore(':')
            return Subscription(name.trim().ifBlank { host }, clean)
        }
    }
}
