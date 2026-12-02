package com.flowzx.android.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.flowzx.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdateInfo(
    val version: String,
    val hasUpdate: Boolean,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkUrl: String?,
    val apkSizeBytes: Long
)

object AppUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/mutsuki14/FlowZX/releases/latest"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun checkLatestRelease(): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "FlowZX-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("GitHub API HTTP $code")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = json.parseToJsonElement(body).jsonObject
                val tag = root["tag_name"]?.jsonPrimitive?.content ?: ""
                val latestVer = tag.removePrefix("v").trim()
                val notes = root["body"]?.jsonPrimitive?.content ?: ""
                val htmlUrl = root["html_url"]?.jsonPrimitive?.content
                    ?: "https://github.com/mutsuki14/FlowZX/releases/latest"

                var apkUrl: String? = null
                var apkSize = 0L
                val assets = root["assets"]?.jsonArray
                if (assets != null) {
                    for (item in assets) {
                        val obj = item.jsonObject
                        val name = obj["name"]?.jsonPrimitive?.content ?: ""
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = obj["browser_download_url"]?.jsonPrimitive?.content
                            apkSize = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                            break
                        }
                    }
                }

                ReleaseUpdateInfo(
                    version = latestVer.ifBlank { BuildConfig.VERSION_NAME },
                    hasUpdate = compareSemver(latestVer, BuildConfig.VERSION_NAME) > 0,
                    releaseNotes = notes,
                    htmlUrl = htmlUrl,
                    apkUrl = apkUrl,
                    apkSizeBytes = apkSize
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        version: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "FlowZX-Android-v$version.apk")
            val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "FlowZX-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) error("Download HTTP $code")
                val total = conn.contentLengthLong
                var downloaded = 0L
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            onProgress(downloaded, total)
                        }
                    }
                }
                outFile
            } finally {
                conn.disconnect()
            }
        }
    }

    fun installApk(context: Context, apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    fun compareSemver(a: String, b: String): Int {
        val pa = a.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
