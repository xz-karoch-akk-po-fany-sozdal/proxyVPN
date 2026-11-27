package com.example.proxyvpn.proxy

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class ProxyType(val label: String) {
    SOCKS5("SOCKS5"),
    SOCKS4("SOCKS4/4a"),
    HTTP("HTTP"),
    SHADOWSOCKS("Shadowsocks"),
    VMESS("VMess"),
    VLESS("VLESS"),
    TROJAN("Trojan"),
    MTPROTO("Telegram / MTProto");

    /** MTProto не гоняется через системный VPN — только применяется внутри Telegram. */
    val isSystemVpn: Boolean get() = this != MTPROTO
}

data class ProxyProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: ProxyType = ProxyType.SOCKS5,
    val server: String = "",
    val port: Int = 1080,
    val username: String = "",
    val password: String = "",
    // Shadowsocks
    val method: String = "aes-256-gcm",
    // VMess / VLESS
    val uuid: String = "",
    val security: String = "auto",
    val flow: String = "",
    // транспорт: tcp | ws | grpc | http | httpupgrade
    val network: String = "tcp",
    val host: String = "",
    val path: String = "",
    val serviceName: String = "",
    // TLS: none | tls | reality
    val tlsMode: String = "none",
    val sni: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val allowInsecure: Boolean = false,
    // MTProto
    val secret: String = "",
) {
    val title: String get() = name.ifBlank { "$server:$port" }
    val summary: String get() = "${type.label} · $server:$port"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("type", type.name)
        .put("server", server).put("port", port)
        .put("username", username).put("password", password)
        .put("method", method).put("uuid", uuid).put("security", security).put("flow", flow)
        .put("network", network).put("host", host).put("path", path).put("serviceName", serviceName)
        .put("tlsMode", tlsMode).put("sni", sni).put("alpn", alpn).put("fingerprint", fingerprint)
        .put("publicKey", publicKey).put("shortId", shortId).put("allowInsecure", allowInsecure)
        .put("secret", secret)

    companion object {
        fun fromJson(o: JSONObject): ProxyProfile = ProxyProfile(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            name = o.optString("name"),
            type = runCatching { ProxyType.valueOf(o.optString("type")) }.getOrDefault(ProxyType.SOCKS5),
            server = o.optString("server"),
            port = o.optInt("port", 1080),
            username = o.optString("username"),
            password = o.optString("password"),
            method = o.optString("method", "aes-256-gcm").ifBlank { "aes-256-gcm" },
            uuid = o.optString("uuid"),
            security = o.optString("security", "auto").ifBlank { "auto" },
            flow = o.optString("flow"),
            network = o.optString("network", "tcp").ifBlank { "tcp" },
            host = o.optString("host"),
            path = o.optString("path"),
            serviceName = o.optString("serviceName"),
            tlsMode = o.optString("tlsMode", "none").ifBlank { "none" },
            sni = o.optString("sni"),
            alpn = o.optString("alpn"),
            fingerprint = o.optString("fingerprint"),
            publicKey = o.optString("publicKey"),
            shortId = o.optString("shortId"),
            allowInsecure = o.optBoolean("allowInsecure", false),
            secret = o.optString("secret"),
        )

        fun listToJson(list: List<ProxyProfile>): JSONArray = JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }

        fun listFromJson(arr: JSONArray): List<ProxyProfile> =
            (0 until arr.length()).mapNotNull { runCatching { fromJson(arr.getJSONObject(it)) }.getOrNull() }
    }
}
