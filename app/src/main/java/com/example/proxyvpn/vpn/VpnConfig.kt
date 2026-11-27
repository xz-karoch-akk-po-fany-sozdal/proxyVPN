package com.example.proxyvpn.vpn

import org.json.JSONArray
import org.json.JSONObject

/** Настройки VPN (не содержат секретов). По умолчанию: все приложения через прокси, QUIC блокируется. */
data class VpnConfig(
    val dns: String = "1.1.1.1",
    val ipv6: Boolean = false,
    val blockQuic: Boolean = true,
    val splitEnabled: Boolean = false,
    val bypassApps: Set<String> = emptySet(),
    val theme: String = "system", // system | light | dark
) {
    /** DNS, который увидят приложения (IPv4-литерал). Сами запросы уходят на удалённую сторону через прокси. */
    val safeDns: String get() = if (IPV4.matches(dns.trim())) dns.trim() else "1.1.1.1"

    fun toJson(): JSONObject = JSONObject()
        .put("dns", dns).put("ipv6", ipv6).put("blockQuic", blockQuic)
        .put("splitEnabled", splitEnabled).put("theme", theme)
        .put("bypassApps", JSONArray(bypassApps.toList()))

    companion object {
        private val IPV4 = Regex("""^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$""")

        fun fromJson(o: JSONObject): VpnConfig {
            val arr = o.optJSONArray("bypassApps") ?: JSONArray()
            return VpnConfig(
                dns = o.optString("dns", "1.1.1.1").ifBlank { "1.1.1.1" },
                ipv6 = o.optBoolean("ipv6", false),
                blockQuic = o.optBoolean("blockQuic", true),
                splitEnabled = o.optBoolean("splitEnabled", false),
                bypassApps = (0 until arr.length()).map { arr.getString(it) }.toSet(),
                theme = o.optString("theme", "system"),
            )
        }
    }
}
