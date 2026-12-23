package com.flowzx.android.vpn

import android.content.Context
import com.flowzx.android.BuildConfig
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream

/** geosite.dat / geoip.dat 中实际存在的规则集名称（大写）。 */
class GeoCodes(val site: Set<String>, val ip: Set<String>)

object GeoAssets {
    @Volatile
    private var cached: GeoCodes? = null

    /** 把随包数据释放到内核读取目录（App 升级后重新释放），返回可用名称；读取失败返回 null（不做名称校验）。 */
    @Synchronized
    fun prepare(context: Context): GeoCodes? {
        cached?.let { return it }
        return runCatching {
            val dir = context.filesDir
            val marker = File(dir, "geo.version")
            val fresh = runCatching { marker.readText() }.getOrNull() == BuildConfig.VERSION_CODE.toString()
            for (name in listOf("geoip.dat", "geosite.dat")) {
                val out = File(dir, name)
                if (fresh && out.length() > 0) continue
                val tmp = File(dir, "$name.tmp")
                context.assets.open(name).use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                check(tmp.renameTo(out)) { "rename $name" }
            }
            marker.writeText(BuildConfig.VERSION_CODE.toString())
            GeoCodes(
                site = File(dir, "geosite.dat").inputStream().use(::readCodes),
                ip = File(dir, "geoip.dat").inputStream().use(::readCodes)
            ).also { cached = it }
        }.getOrNull()
    }

    /** 顶层是 repeated message（0x0a len body），body 首字段即名称（0x0a len code）；其余内容直接跳过。 */
    fun readCodes(stream: InputStream): Set<String> {
        val input = BufferedInputStream(stream, 1 shl 16)
        val codes = HashSet<String>()
        while (true) {
            val tag = input.read()
            if (tag < 0) return codes
            check(tag == 0x0a)
            var left = varint(input)
            check(input.read() == 0x0a)
            val len = input.read()
            val code = ByteArray(len)
            var n = 0
            while (n < len) n += input.read(code, n, len - n).also { if (it < 0) throw EOFException() }
            codes += String(code).uppercase()
            left -= 2 + len
            while (left > 0) {
                val s = input.skip(left)
                if (s > 0) left -= s else if (input.read() >= 0) left-- else throw EOFException()
            }
        }
    }

    private fun varint(input: InputStream): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw EOFException()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }
}
