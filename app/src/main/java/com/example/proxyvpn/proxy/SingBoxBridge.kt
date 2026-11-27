package com.example.proxyvpn.proxy

import android.content.Context
import com.example.proxyvpn.data.ServiceLog
import com.example.proxyvpn.vpn.VpnConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * Запускает sing-box (libsingbox.so из nativeLibraryDir) как дочерний процесс с одним локальным
 * входом mixed (SOCKS5) на 127.0.0.1:<случайный порт> с одноразовым логином/паролем.
 * Трафик из TUN приходит сюда через tun2socks (hev-socks5-tunnel) и уходит в выбранный outbound.
 *
 * Дочерний процесс имеет тот же UID, что и приложение, а приложение исключено из VPN
 * (addDisallowedApplication), поэтому его соединения с прокси-сервером не зацикливаются в TUN.
 */
class SingBoxBridge(private val ctx: Context) {

    class Handle(val port: Int, val user: String, val pass: String)

    private var process: Process? = null
    private var reader: Thread? = null
    private val workDir = File(ctx.filesDir, "sb")
    private val cfgFile = File(workDir, "config.json")

    fun start(profile: ProxyProfile, cfg: VpnConfig): Handle {
        require(profile.type.isSystemVpn) { "MTProto нельзя запускать как системный VPN" }
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libsingbox.so")
        check(bin.exists()) { "Ядро sing-box не найдено в APK (libsingbox.so)" }
        workDir.mkdirs()

        val port = freePort()
        val user = randomHex(8)
        val pass = randomHex(16)
        cfgFile.writeText(buildConfig(profile, cfg, port, user, pass).toString())

        val pb = ProcessBuilder(bin.absolutePath, "run", "-c", cfgFile.absolutePath, "-D", workDir.absolutePath)
            .directory(workDir)
            .redirectErrorStream(true)
        val p = pb.start()
        process = p

        // Вывод ядра: уровень "fatal" — только причина аварийного останова. Хранится не более 20 строк.
        val tail = ArrayDeque<String>()
        reader = Thread {
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(tail) { tail.addLast(line.take(200)); if (tail.size > 20) tail.removeFirst() }
                }
            }
        }.also { it.isDaemon = true; it.start() }

        // Ждём, пока поднимется локальный SOCKS-порт
        val deadline = System.currentTimeMillis() + 10_000
        var ready = false
        while (System.currentTimeMillis() < deadline) {
            if (!p.isAlive) {
                val msg = synchronized(tail) { tail.joinToString(" | ") }
                cfgFile.delete()
                throw IllegalStateException("sing-box завершился (код ${p.exitValue()}): ${msg.ifBlank { "нет вывода" }}")
            }
            try {
                Socket().use { it.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 300) }
                ready = true
                break
            } catch (_: Exception) {
                Thread.sleep(100)
            }
        }
        cfgFile.delete() // секреты профиля больше не лежат на диске
        if (!ready) {
            stop()
            throw IllegalStateException("sing-box не запустился за 10 секунд")
        }
        ServiceLog.log(ctx, "I", "ядро запущено")
        return Handle(port, user, pass)
    }

    fun isAlive(): Boolean = process?.isAlive == true

    fun stop() {
        val p = process
        process = null
        if (p != null) {
            runCatching { p.destroy() }
            val ok = runCatching { p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) }.getOrDefault(false)
            if (!ok) runCatching { p.destroyForcibly() }
            runCatching { p.inputStream.close() }
        }
        reader = null
        runCatching { cfgFile.delete() }
    }

    // ---------- конфигурация ----------

    private fun freePort(): Int = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    private fun randomHex(bytes: Int): String {
        val b = ByteArray(bytes)
        SecureRandom().nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    fun buildConfig(p: ProxyProfile, cfg: VpnConfig, port: Int, user: String, pass: String): JSONObject {
        // DNS: приложения шлют запросы на cfg.safeDns:53 внутрь TUN -> hijack-dns -> резолвер "remote"
        // ходит TCP через outbound "proxy" (удалённый DNS). "local" нужен только чтобы один раз
        // узнать IP самого прокси-сервера, если он задан доменом (иначе курица и яйцо).
        val dns = JSONObject()
            .put(
                "servers", JSONArray()
                    .put(JSONObject().put("type", "tcp").put("tag", "remote").put("server", cfg.safeDns).put("detour", "proxy"))
                    .put(JSONObject().put("type", "udp").put("tag", "local").put("server", "1.1.1.1"))
            )
            .put("final", "remote")
            .put("strategy", if (cfg.ipv6) "prefer_ipv4" else "ipv4_only")

        val rules = JSONArray()
            .put(JSONObject().put("action", "sniff"))
            .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
            .put(JSONObject().put("port", JSONArray().put(53)).put("action", "hijack-dns"))
        if (cfg.blockQuic) {
            // QUIC (UDP/443) режем: браузеры и приложения откатываются на TCP/HTTP2, который через прокси стабилен
            rules.put(JSONObject().put("network", "udp").put("port", JSONArray().put(443)).put("action", "reject"))
        }

        val route = JSONObject()
            .put("rules", rules)
            .put("final", "proxy")
            .put("default_domain_resolver", "local")

        val inbound = JSONObject()
            .put("type", "mixed").put("tag", "in")
            .put("listen", "127.0.0.1").put("listen_port", port)
            .put("users", JSONArray().put(JSONObject().put("username", user).put("password", pass)))

        return JSONObject()
            .put("log", JSONObject().put("level", "fatal").put("timestamp", false))
            .put("dns", dns)
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(outbound(p)))
            .put("route", route)
    }

    private fun outbound(p: ProxyProfile): JSONObject {
        val o = JSONObject().put("tag", "proxy").put("server", p.server).put("server_port", p.port)
        when (p.type) {
            ProxyType.SOCKS5, ProxyType.SOCKS4 -> {
                o.put("type", "socks")
                o.put("version", if (p.type == ProxyType.SOCKS4) "4a" else "5")
                if (p.username.isNotEmpty()) o.put("username", p.username)
                if (p.password.isNotEmpty() && p.type == ProxyType.SOCKS5) o.put("password", p.password)
            }
            ProxyType.HTTP -> {
                o.put("type", "http")
                if (p.username.isNotEmpty()) o.put("username", p.username).put("password", p.password)
                tls(p)?.let { o.put("tls", it) }
            }
            ProxyType.SHADOWSOCKS -> {
                o.put("type", "shadowsocks").put("method", p.method).put("password", p.password)
            }
            ProxyType.VMESS -> {
                o.put("type", "vmess").put("uuid", p.uuid).put("security", p.security.ifBlank { "auto" })
                    .put("alter_id", 0).put("packet_encoding", "xudp")
                tls(p)?.let { o.put("tls", it) }
                transport(p)?.let { o.put("transport", it) }
            }
            ProxyType.VLESS -> {
                o.put("type", "vless").put("uuid", p.uuid).put("packet_encoding", "xudp")
                if (p.flow.isNotBlank()) o.put("flow", p.flow)
                tls(p)?.let { o.put("tls", it) }
                transport(p)?.let { o.put("transport", it) }
            }
            ProxyType.TROJAN -> {
                o.put("type", "trojan").put("password", p.password)
                tls(p)?.let { o.put("tls", it) }
                transport(p)?.let { o.put("transport", it) }
            }
            ProxyType.MTPROTO -> error("unreachable")
        }
        return o
    }

    private fun tls(p: ProxyProfile): JSONObject? {
        if (p.tlsMode == "none") return null
        val t = JSONObject().put("enabled", true)
        val sni = p.sni.ifBlank { p.host.ifBlank { p.server } }
        t.put("server_name", sni)
        if (p.allowInsecure) t.put("insecure", true)
        val alpn = p.alpn.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (alpn.isNotEmpty()) t.put("alpn", JSONArray(alpn))
        if (p.fingerprint.isNotBlank() || p.tlsMode == "reality") {
            t.put("utls", JSONObject().put("enabled", true).put("fingerprint", p.fingerprint.ifBlank { "chrome" }))
        }
        if (p.tlsMode == "reality") {
            t.put("reality", JSONObject().put("enabled", true).put("public_key", p.publicKey).put("short_id", p.shortId))
        }
        return t
    }

    private fun transport(p: ProxyProfile): JSONObject? = when (p.network) {
        "ws" -> JSONObject().put("type", "ws").put("path", p.path.ifBlank { "/" }).also {
            if (p.host.isNotBlank()) it.put("headers", JSONObject().put("Host", p.host))
        }
        "grpc" -> JSONObject().put("type", "grpc").put("service_name", p.serviceName)
        "http" -> JSONObject().put("type", "http").put("path", p.path.ifBlank { "/" }).also {
            if (p.host.isNotBlank()) it.put("host", JSONArray().put(p.host))
        }
        "httpupgrade" -> JSONObject().put("type", "httpupgrade").put("path", p.path.ifBlank { "/" }).also {
            if (p.host.isNotBlank()) it.put("host", p.host)
        }
        else -> null
    }
}
