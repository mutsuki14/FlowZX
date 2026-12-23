package com.flowzx.android.vpn

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.flowzx.android.model.ServerNode
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import libv2ray.Libv2ray

/**
 * 在独立的 :probe 进程里用真实内核测速。每次测速都会新建内核实例并覆盖进程级的 DNS / 出站管理器，
 * 放在主进程会让正在运行的 VPN 改用测速实例的解析器。
 */
class DelayProbe : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val delay = runCatching {
            Libv2ray.measureOutboundDelay(extras?.getString(CONFIG), extras?.getString(URL))
        }.getOrDefault(-1L)
        return Bundle().apply { putLong(DELAY, delay) }
    }

    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, args: Array<String>?): Int = 0

    companion object {
        private const val CONFIG = "config"
        private const val URL = "url"
        private const val DELAY = "delay"

        fun config(node: ServerNode): String = buildJsonObject {
            put("log", buildJsonObject { put("loglevel", "none") })
            put("outbounds", buildJsonArray { add(OutboundBuilder.build(node, "proxy")) })
        }.toString()

        /** 阻塞调用；毫秒，失败返回 null。 */
        fun measure(context: Context, node: ServerNode, url: String): Int? = runCatching {
            val args = Bundle().apply {
                putString(CONFIG, config(node))
                putString(URL, url)
            }
            context.contentResolver.call(Uri.parse("content://${context.packageName}.probe"), "measure", null, args)
                ?.getLong(DELAY, -1L)?.takeIf { it >= 0 }?.toInt()?.coerceAtLeast(1)
        }.getOrNull()
    }
}
