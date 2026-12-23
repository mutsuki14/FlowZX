package com.flowzx.android.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.system.OsConstants
import androidx.annotation.RequiresApi
import libv2ray.ProcessFinder
import java.net.InetSocketAddress

/** 内核按应用匹配规则时，用连接四元组向系统查询归属 UID。 */
@RequiresApi(Build.VERSION_CODES.Q)
class ConnectionOwnerFinder(context: Context) : ProcessFinder {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    override fun findProcessByConnection(
        network: String?, srcIp: String?, srcPort: Long, destIp: String?, destPort: Long
    ): Long = runCatching {
        val protocol = if (network == "udp") OsConstants.IPPROTO_UDP else OsConstants.IPPROTO_TCP
        cm.getConnectionOwnerUid(
            protocol, InetSocketAddress(srcIp, srcPort.toInt()), InetSocketAddress(destIp, destPort.toInt())
        ).toLong()
    }.getOrDefault(Process.INVALID_UID.toLong())
}
