package com.hzu.campus.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 校内网络可达性探测。
 *
 * 为什么需要它：
 *   「连不上」和「密码错了」在用户眼里是一样的，但处理方式完全相反。
 *   访问校内站超时 → 应该提示「开 aTrust / 连校园网」；
 *   访问校内站返回登录页 → 才是「重新登录」。
 *   把前者说成后者，用户会白输一遍密码（甚至被正方锁号）。
 *
 * 三条路：
 *   1. 校园网直连   —— 最快，命中就直接用
 *   2. aTrust 隧道  —— 系统里有 VpnService 活动，说明隧道已建
 *   3. 都没有       —— 引导用户去开
 */
object CampusNetwork {

    private const val PROBE_HOST = "zfjw.zjhzu.edu.cn"
    private const val PROBE_PORT = 443
    private const val TIMEOUT_MS = 2500

    enum class State {
        /** 校园网内，校内站直连可达 */
        CAMPUS,
        /** 有 VPN 隧道（aTrust 已连接） */
        TUNNEL,
        /** 两者都没有 —— 校外且没开 VPN */
        OFFLINE,
        /** 连公网都不通 */
        NO_INTERNET
    }

    data class Result(
        val state: State,
        val detail: String,
        val hint: String
    )

    fun probe(ctx: Context): Result {
        val hasVpn = hasVpnTransport(ctx)
        val inCampus = httpProbe()

        return when {
            inCampus -> Result(
                State.CAMPUS,
                "当前在校园网内，校内站直连可达",
                ""
            )
            hasVpn -> Result(
                State.TUNNEL,
                "aTrust 已连接",
                "已通过隧道。若个别站点打不开，可能该站点未在校内发布；打开任意校内站试试。"
            )
            !hasInternet(ctx) -> Result(
                State.NO_INTERNET,
                "手机没有联网",
                "请检查 Wi-Fi 或移动数据"
            )
            else -> Result(
                State.OFFLINE,
                "不在校园网内，且没有检测到 VPN",
                "校外访问需要先打开 aTrust（服务器 at.zjhzu.edu.cn，" +
                        "登录方式选「湖州学院认证」并开启隧道访问）。"
            )
        }
    }

    /**
     * 真实 HTTP 探测，不只测 TCP。
     * 原因：aTrust 对未发布的校内域名会返回自己的 404 页（TCP 一定通），
     * 只测端口会把"校外+无隧道"误判成"在校园网内"。
     * 用 DNS 判断：在校园网内，校内域名解析到内网段（172.x/192.168.x/10.x）；
     * 校外解析失败或指向公网。
     */
    private fun httpProbe(): Boolean {
        return try {
            val addr = java.net.InetAddress.getByName(PROBE_HOST)
            val ip = addr.hostAddress ?: return false
            ip.startsWith("172.") || ip.startsWith("192.168.") || ip.startsWith("10.")
        } catch (_: Exception) {
            false
        }
    }

    /** 系统里是否有活动的 VPN 网络（aTrust 用的是 VpnService） */
    private fun hasVpnTransport(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return try {
            cm.allNetworks.any { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@any false
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun hasInternet(ctx: Context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val n = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(n) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun tcpReachable(host: String, port: Int): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            true
        }
    } catch (_: Exception) {
        false
    }
}
