package com.flowzx.android.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.flowzx.android.BuildConfig
import com.flowzx.android.model.LogEntry
import java.io.File

object LogExport {
    private val URL = Regex("""(https?://)([^/\s?#@]*@)?([^/\s?#]+)[^\s]*""", RegexOption.IGNORE_CASE)
    private val NODE_LINK = Regex("""\b(vless|vmess|trojan|ss|hysteria2|hy2|tuic)://\S+""", RegexOption.IGNORE_CASE)

    /** 订阅地址里的令牌、节点链接里的密码不能随日志外传。 */
    fun redact(text: String): String =
        text.replace(URL) { "${it.groupValues[1]}${it.groupValues[3]}/…" }.replace(NODE_LINK) { "${it.groupValues[1]}://…" }

    fun format(logs: List<LogEntry>): String =
        logs.joinToString("\n") { "${it.timestamp} ${it.level} ${redact(it.message)}" }

    fun share(context: Context, logs: List<LogEntry>) {
        val header = "FlowZX ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "${Build.MANUFACTURER} ${Build.MODEL} · ${Build.SUPPORTED_ABIS.firstOrNull()}\n\n"
        val file = File(context.cacheDir, "logs/flowzx-log.txt").apply {
            parentFile?.mkdirs()
            writeText(header + format(logs))
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, null))
    }
}
