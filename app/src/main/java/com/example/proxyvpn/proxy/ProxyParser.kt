package com.example.proxyvpn.proxy

import android.net.Uri
import android.util.Base64
import org.json.JSONObject

/**
 * Разбор ссылок: socks://, socks5://, socks4://, socks4a://, http://, ss://, vmess://, vless://,
 * trojan://, tg://proxy?..., https://t.me/proxy?...
 * Возвращает null, если ссылка не распознана или содержит неподдерживаемые параметры.
 */
object ProxyParser {

    fun parse(raw: String): ProxyProfile? {
        val s = raw.lines().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        return try {
            when {
                s.startsWith("vmess://", true) -> vmess(s)
                s.startsWith("vless://", true) -> vless(s)
                s.startsWith("trojan://", true) -> trojan(s)
                s.startsWith("ss://", true) -> shadowsocks(s)
                s.startsWith("socks://", true) || s.startsWith("socks5://", true) ||
                    s.startsWith("socks4://", true) || s.startsWith("socks4a://", true) -> socks(s)
                s.startsWith("http://", true) -> http(s)
                s.startsWith("tg://proxy", true) || s.contains("t.me/proxy", true) -> mtproto(s)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun b64(s: String): String {
        var t = s.trim().replace('-', '+').replace('_', '/')
        while (t.length % 4 != 0) t += "="
        return String(Base64.decode(t, Base64.DEFAULT), Charsets.UTF_8)
    }

    private fun hostPort(hp: String): Pair<String, Int> {
        val t = hp.trim().trimEnd('/')
        val i = t.lastIndexOf(':')
        require(i > 0)
        return t.substring(0, i).trim('[', ']') to t.substring(i + 1).toInt()
    }

    private fun normNet(n: String): String = when (n.lowercase()) {
        "ws", "websocket" -> "ws"
        "grpc" -> "grpc"
        "h2", "http" -> "http"
        "httpupgrade" -> "httpupgrade"
        else -> "tcp"
    }

    private fun vmess(s: String): ProxyProfile {
        val o = JSONObject(b64(s.substring(8)))
        val net = normNet(o.optString("net", "tcp"))
        val path = o.optString("path")
        return ProxyProfile(
            name = o.optString("ps").ifBlank { o.getString("add") },
            type = ProxyType.VMESS,
            server = o.getString("add"),
            port = o.get("port").toString().toInt(),
            uuid = o.getString("id"),
            security = o.optString("scy", "auto").ifBlank { "auto" },
            network = net,
            host = o.optString("host"),
            path = if (net == "grpc") "" else path,
            serviceName = if (net == "grpc") path else "",
            tlsMode = if (o.optString("tls") == "tls") "tls" else "none",
            sni = o.optString("sni"),
            alpn = o.optString("alpn"),
            fingerprint = o.optString("fp"),
        )
    }

    private fun vless(s: String): ProxyProfile {
        val u = Uri.parse(s)
        fun q(k: String) = u.getQueryParameter(k).orEmpty()
        val host = u.host.orEmpty().trim('[', ']')
        val sec = q("security").lowercase()
        return ProxyProfile(
            name = u.fragment.orEmpty().ifBlank { host },
            type = ProxyType.VLESS,
            server = host,
            port = if (u.port > 0) u.port else 443,
            uuid = u.userInfo.orEmpty(),
            flow = q("flow"),
            network = normNet(q("type").ifBlank { "tcp" }),
            host = q("host"),
            path = q("path"),
            serviceName = q("serviceName"),
            tlsMode = when (sec) { "tls" -> "tls"; "reality" -> "reality"; else -> "none" },
            sni = q("sni"),
            alpn = q("alpn"),
            fingerprint = q("fp"),
            publicKey = q("pbk"),
            shortId = q("sid"),
            allowInsecure = q("allowInsecure") == "1" || q("insecure") == "1",
        )
    }

    private fun trojan(s: String): ProxyProfile {
        val u = Uri.parse(s)
        fun q(k: String) = u.getQueryParameter(k).orEmpty()
        val host = u.host.orEmpty().trim('[', ']')
        val sec = q("security").lowercase()
        return ProxyProfile(
            name = u.fragment.orEmpty().ifBlank { host },
            type = ProxyType.TROJAN,
            server = host,
            port = if (u.port > 0) u.port else 443,
            password = u.userInfo.orEmpty(),
            network = normNet(q("type").ifBlank { "tcp" }),
            host = q("host"),
            path = q("path"),
            serviceName = q("serviceName"),
            tlsMode = if (sec == "none") "none" else "tls",
            sni = q("sni").ifBlank { q("peer") },
            alpn = q("alpn"),
            fingerprint = q("fp"),
            allowInsecure = q("allowInsecure") == "1" || q("insecure") == "1",
        )
    }

    private fun shadowsocks(s: String): ProxyProfile {
        var body = s.substring(5)
        var name = ""
        val hash = body.indexOf('#')
        if (hash >= 0) {
            name = Uri.decode(body.substring(hash + 1))
            body = body.substring(0, hash)
        }
        val qi = body.indexOf('?')
        if (qi >= 0) {
            val query = body.substring(qi + 1)
            body = body.substring(0, qi)
            // SIP003-плагины (obfs, v2ray-plugin) ядро без плагинов не поддерживает
            if (query.contains("plugin=")) return error("plugin")
        }
        body = body.trimEnd('/')
        val method: String
        val password: String
        val server: String
        val port: Int
        if (body.contains('@')) {
            val at = body.lastIndexOf('@')
            val userInfo = body.substring(0, at)
            val hp = hostPort(body.substring(at + 1))
            val mp = if (userInfo.contains(':')) Uri.decode(userInfo) else b64(userInfo)
            val c = mp.indexOf(':')
            require(c > 0)
            method = mp.substring(0, c)
            password = mp.substring(c + 1)
            server = hp.first
            port = hp.second
        } else {
            val dec = b64(body)
            val at = dec.lastIndexOf('@')
            require(at > 0)
            val mp = dec.substring(0, at)
            val hp = hostPort(dec.substring(at + 1))
            val c = mp.indexOf(':')
            require(c > 0)
            method = mp.substring(0, c)
            password = mp.substring(c + 1)
            server = hp.first
            port = hp.second
        }
        return ProxyProfile(
            name = name.ifBlank { server },
            type = ProxyType.SHADOWSOCKS,
            server = server, port = port, method = method, password = password,
        )
    }

    private fun error(@Suppress("UNUSED_PARAMETER") why: String): ProxyProfile = throw IllegalArgumentException()

    private fun socks(s: String): ProxyProfile {
        val u = Uri.parse(s)
        val scheme = u.scheme.orEmpty().lowercase()
        var user = ""
        var pass = ""
        val ui = u.userInfo.orEmpty()
        if (ui.isNotEmpty()) {
            val plain = if (ui.contains(':')) ui else runCatching { b64(ui) }.getOrDefault(ui)
            val c = plain.indexOf(':')
            if (c >= 0) { user = plain.substring(0, c); pass = plain.substring(c + 1) } else user = plain
        }
        val host = u.host.orEmpty().trim('[', ']')
        return ProxyProfile(
            name = u.fragment.orEmpty().ifBlank { host },
            type = if (scheme.startsWith("socks4")) ProxyType.SOCKS4 else ProxyType.SOCKS5,
            server = host,
            port = if (u.port > 0) u.port else 1080,
            username = user, password = pass,
        )
    }

    private fun http(s: String): ProxyProfile {
        val u = Uri.parse(s)
        val ui = u.userInfo.orEmpty()
        val c = ui.indexOf(':')
        val host = u.host.orEmpty().trim('[', ']')
        return ProxyProfile(
            name = u.fragment.orEmpty().ifBlank { host },
            type = ProxyType.HTTP,
            server = host,
            port = if (u.port > 0) u.port else 8080,
            username = if (c >= 0) ui.substring(0, c) else ui,
            password = if (c >= 0) ui.substring(c + 1) else "",
        )
    }

    private fun mtproto(s: String): ProxyProfile {
        val u = Uri.parse(s.replace("https://t.me/proxy", "tg://proxy", ignoreCase = true))
        val server = u.getQueryParameter("server").orEmpty()
        val port = u.getQueryParameter("port")?.toIntOrNull() ?: 443
        val secret = u.getQueryParameter("secret").orEmpty()
        require(server.isNotEmpty() && secret.isNotEmpty())
        return ProxyProfile(
            name = "Telegram $server",
            type = ProxyType.MTPROTO,
            server = server, port = port, secret = secret,
        )
    }
}
