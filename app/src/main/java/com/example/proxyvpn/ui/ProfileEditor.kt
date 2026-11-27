package com.example.proxyvpn.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.proxyvpn.proxy.ProxyParser
import com.example.proxyvpn.proxy.ProxyProfile
import com.example.proxyvpn.proxy.ProxyType
import com.example.proxyvpn.ui.components.ChipRow
import com.example.proxyvpn.ui.components.Field

private val SS_METHODS = listOf(
    "aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
    "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
)

@Composable
fun ProfileEditor(initial: ProxyProfile, onSave: (ProxyProfile) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var p by remember { mutableStateOf(initial) }
    var link by remember { mutableStateOf("") }
    BackHandler(onBack = onCancel)

    fun applyLink(text: String) {
        val parsed = ProxyParser.parse(text)
        if (parsed == null) {
            Toast.makeText(ctx, "Ссылка не распознана или не поддерживается", Toast.LENGTH_LONG).show()
        } else {
            p = parsed.copy(id = p.id)
            link = ""
        }
    }

    val t = p.type
    val web = t == ProxyType.VMESS || t == ProxyType.VLESS || t == ProxyType.TROJAN

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            if (initial.server.isEmpty()) "Новый профиль" else "Изменить профиль",
            style = MaterialTheme.typography.headlineSmall,
        )

        Field("Вставить ссылку (ss:// vmess:// vless:// trojan:// socks:// tg://proxy…)", link, { link = it })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { applyLink(link) }, enabled = link.isNotBlank()) { Text("Разобрать") }
            OutlinedButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val txt = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                applyLink(txt)
            }) { Text("Из буфера") }
        }
        Spacer(Modifier.height(4.dp))

        Text("Протокол", style = MaterialTheme.typography.labelLarge)
        ChipRow(ProxyType.values().map { it.name to it.label }, t.name) { p = p.copy(type = ProxyType.valueOf(it)) }

        Field("Название", p.name, { p = p.copy(name = it) })
        Field("Адрес сервера", p.server, { p = p.copy(server = it.trim()) })
        Field("Порт", p.port.toString(), { p = p.copy(port = it.filter(Char::isDigit).take(5).toIntOrNull() ?: 0) }, KeyboardType.Number)

        when (t) {
            ProxyType.SOCKS5, ProxyType.SOCKS4, ProxyType.HTTP -> {
                Field("Логин (необязательно)", p.username, { p = p.copy(username = it) })
                if (t != ProxyType.SOCKS4) Field("Пароль", p.password, { p = p.copy(password = it) }, secret = true)
                if (t == ProxyType.HTTP) TlsSection(p) { p = it }
            }
            ProxyType.SHADOWSOCKS -> {
                Text("Метод шифрования", style = MaterialTheme.typography.labelLarge)
                ChipRow(SS_METHODS.map { it to it }, p.method) { p = p.copy(method = it) }
                Field("Метод (вручную)", p.method, { p = p.copy(method = it.trim()) })
                Field("Пароль", p.password, { p = p.copy(password = it) }, secret = true)
            }
            ProxyType.VMESS, ProxyType.VLESS -> {
                Field("UUID", p.uuid, { p = p.copy(uuid = it.trim()) })
                if (t == ProxyType.VMESS) Field("Шифрование (security)", p.security, { p = p.copy(security = it.trim()) })
                if (t == ProxyType.VLESS) Field("Flow (например xtls-rprx-vision)", p.flow, { p = p.copy(flow = it.trim()) })
            }
            ProxyType.TROJAN -> Field("Пароль", p.password, { p = p.copy(password = it) }, secret = true)
            ProxyType.MTPROTO -> {
                Field("Secret", p.secret, { p = p.copy(secret = it.trim()) })
                Text(
                    "MTProto не идёт через системный VPN: профиль применяется только внутри Telegram кнопкой «Применить в Telegram».",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        if (web) {
            Text("Транспорт", style = MaterialTheme.typography.labelLarge)
            ChipRow(
                listOf("tcp" to "TCP", "ws" to "WebSocket", "grpc" to "gRPC", "http" to "HTTP/2", "httpupgrade" to "HTTPUpgrade"),
                p.network,
            ) { p = p.copy(network = it) }
            if (p.network == "ws" || p.network == "http" || p.network == "httpupgrade") {
                Field("Host", p.host, { p = p.copy(host = it.trim()) })
                Field("Path", p.path, { p = p.copy(path = it.trim()) })
            }
            if (p.network == "grpc") Field("serviceName", p.serviceName, { p = p.copy(serviceName = it.trim()) })

            Text("Безопасность", style = MaterialTheme.typography.labelLarge)
            ChipRow(listOf("none" to "Нет", "tls" to "TLS", "reality" to "Reality"), p.tlsMode) { p = p.copy(tlsMode = it) }
            if (p.tlsMode != "none") TlsFields(p) { p = it }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val valid = p.server.isNotBlank() && p.port in 1..65535 && when (t) {
                ProxyType.VMESS, ProxyType.VLESS -> p.uuid.isNotBlank()
                ProxyType.TROJAN -> p.password.isNotBlank()
                ProxyType.SHADOWSOCKS -> p.password.isNotBlank() && p.method.isNotBlank()
                ProxyType.MTPROTO -> p.secret.isNotBlank()
                else -> true
            }
            Button(onClick = { onSave(p) }, enabled = valid) { Text("Сохранить") }
            OutlinedButton(onClick = onCancel) { Text("Отмена") }
        }
    }
}

@Composable
private fun TlsSection(p: ProxyProfile, onChange: (ProxyProfile) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("TLS (HTTPS-прокси)", Modifier.weight(1f))
        Switch(checked = p.tlsMode == "tls", onCheckedChange = { onChange(p.copy(tlsMode = if (it) "tls" else "none")) })
    }
    if (p.tlsMode == "tls") TlsFields(p, onChange)
}

@Composable
private fun TlsFields(p: ProxyProfile, onChange: (ProxyProfile) -> Unit) {
    Field("SNI", p.sni, { onChange(p.copy(sni = it.trim())) })
    Field("ALPN (через запятую, например h2,http/1.1)", p.alpn, { onChange(p.copy(alpn = it.trim())) })
    Field("uTLS fingerprint (chrome, firefox, safari…)", p.fingerprint, { onChange(p.copy(fingerprint = it.trim())) })
    if (p.tlsMode == "reality") {
        Field("Reality public key", p.publicKey, { onChange(p.copy(publicKey = it.trim())) })
        Field("Reality short id", p.shortId, { onChange(p.copy(shortId = it.trim())) })
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Не проверять сертификат (небезопасно)", Modifier.weight(1f))
        Switch(checked = p.allowInsecure, onCheckedChange = { onChange(p.copy(allowInsecure = it)) })
    }
}
