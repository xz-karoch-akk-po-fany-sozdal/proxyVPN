package com.example.proxyvpn.vpn

import android.content.Context
import com.example.proxyvpn.proxy.SingBoxBridge
import hev.htproxy.TProxyService
import java.io.File

/**
 * Обёртка над hev-socks5-tunnel (tun2socks): читает IP-пакеты из TUN-дескриптора и
 * пересылает TCP/UDP на локальный SOCKS5-вход sing-box. Работает в нативном потоке внутри процесса :vpn.
 */
class Tun2SocksEngine(private val ctx: Context) {

    private val cfgFile = File(ctx.filesDir, "hev.yml")

    fun start(tunFd: Int, h: SingBoxBridge.Handle, ipv6: Boolean) {
        val yaml = buildString {
            appendLine("tunnel:")
            appendLine("  mtu: ${ProxyVpnService.MTU}")
            appendLine("  ipv4: ${ProxyVpnService.TUN_ADDR4}")
            // Без ipv6-секции пакеты IPv6 из TUN отбрасываются (маршрут ::/0 при этом есть) — утечки нет.
            if (ipv6) appendLine("  ipv6: '${ProxyVpnService.TUN_ADDR6}'")
            appendLine("socks5:")
            appendLine("  port: ${h.port}")
            appendLine("  address: 127.0.0.1")
            appendLine("  udp: 'udp'")
            appendLine("  username: '${h.user}'")
            appendLine("  password: '${h.pass}'")
            appendLine("misc:")
            appendLine("  task-stack-size: 36864")
            appendLine("  tcp-buffer-size: 16384")
            appendLine("  connect-timeout: 10000")
            appendLine("  log-level: error")
        }
        cfgFile.writeText(yaml)
        val ok = TProxyService.TProxyStartService(cfgFile.absolutePath, tunFd)
        check(ok) { "Не удалось запустить tun2socks" }
    }

    fun isRunning(): Boolean = runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(false)

    /** [tx_packets, tx_bytes, rx_packets, rx_bytes] */
    fun stats(): LongArray = runCatching { TProxyService.TProxyGetStats() }.getOrDefault(LongArray(4))

    fun stop() {
        runCatching { TProxyService.TProxyStopService() }
        runCatching { cfgFile.delete() }
    }
}
