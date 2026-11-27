package com.example.proxyvpn.data

import android.content.Context
import com.example.proxyvpn.proxy.ProxyProfile
import com.example.proxyvpn.vpn.VpnConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Живёт только в UI-процессе. Сервис :vpn получает профиль и настройки через Intent. */
class ProfileRepository(ctx: Context) {
    private val secure = SecurePrefs.create(ctx)
    private val plain = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<ProxyProfile>> = _profiles

    private val _selectedId = MutableStateFlow(plain.getString("selected", null))
    val selectedId: StateFlow<String?> = _selectedId

    private val _settings = MutableStateFlow(
        runCatching { VpnConfig.fromJson(JSONObject(plain.getString("cfg", "{}") ?: "{}")) }.getOrDefault(VpnConfig())
    )
    val settings: StateFlow<VpnConfig> = _settings

    private fun loadProfiles(): List<ProxyProfile> = runCatching {
        ProxyProfile.listFromJson(JSONArray(secure.getString("profiles", "[]") ?: "[]"))
    }.getOrDefault(emptyList())

    private fun saveProfiles(list: List<ProxyProfile>) {
        secure.edit().putString("profiles", ProxyProfile.listToJson(list).toString()).apply()
        _profiles.value = list
    }

    fun selected(): ProxyProfile? = _profiles.value.firstOrNull { it.id == _selectedId.value }

    fun upsert(p: ProxyProfile) {
        val cur = _profiles.value
        val next = if (cur.any { it.id == p.id }) cur.map { if (it.id == p.id) p else it } else cur + p
        saveProfiles(next)
        if (_selectedId.value == null) select(p.id)
    }

    fun delete(id: String) {
        saveProfiles(_profiles.value.filterNot { it.id == id })
        if (_selectedId.value == id) select(_profiles.value.firstOrNull()?.id)
    }

    fun select(id: String?) {
        _selectedId.value = id
        plain.edit().putString("selected", id).apply()
    }

    fun updateSettings(f: (VpnConfig) -> VpnConfig) {
        val n = f(_settings.value)
        _settings.value = n
        plain.edit().putString("cfg", n.toJson().toString()).apply()
    }

    /** Экспорт содержит секреты в открытом виде — хранить файл аккуратно. */
    fun exportJson(): String = JSONObject()
        .put("version", 1)
        .put("profiles", ProxyProfile.listToJson(_profiles.value))
        .toString(2)

    /** Возвращает число импортированных профилей (дубликаты по id заменяются). */
    fun importJson(text: String): Int {
        val root = JSONObject(text)
        val incoming = ProxyProfile.listFromJson(root.getJSONArray("profiles"))
        var cur = _profiles.value
        for (p in incoming) cur = if (cur.any { it.id == p.id }) cur.map { if (it.id == p.id) p else it } else cur + p
        saveProfiles(cur)
        if (_selectedId.value == null) select(cur.firstOrNull()?.id)
        return incoming.size
    }
}
