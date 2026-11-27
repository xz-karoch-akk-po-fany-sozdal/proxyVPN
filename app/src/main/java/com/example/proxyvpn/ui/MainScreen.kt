package com.example.proxyvpn.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.proxyvpn.App
import com.example.proxyvpn.proxy.ProxyParser
import com.example.proxyvpn.proxy.ProxyType
import com.example.proxyvpn.proxy.TunnelHttp
import com.example.proxyvpn.telegram.TelegramProxyApplier
import com.example.proxyvpn.ui.components.ConnectButton
import com.example.proxyvpn.ui.components.formatBytes
import com.example.proxyvpn.ui.components.formatDuration
import com.example.proxyvpn.ui.components.statusColor
import com.example.proxyvpn.vpn.VpnController
import com.example.proxyvpn.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainScreen(onToggle: () -> Unit) {
    val ctx = LocalContext.current
    val repo = App.repo
    val vpn by VpnController.state.collectAsState()
    val profiles by repo.profiles.collectAsState()
    val selectedId by repo.selectedId.collectAsState()
    val selected = profiles.firstOrNull { it.id == selectedId }
    val scope = rememberCoroutineScope()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showSheet by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // Тикер для таймера работает только пока VPN подключён
    LaunchedEffect(vpn.state, vpn.startTime) {
        while (vpn.state == VpnState.CONNECTED) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(vpn.state) { if (vpn.state != VpnState.CONNECTED) checkResult = null }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    fun runCheck(host: String, path: String, format: (String) -> String) {
        if (vpn.state != VpnState.CONNECTED || vpn.socksPort == 0) {
            toast("Сначала подключитесь к VPN"); return
        }
        busy = true
        checkResult = "Проверка…"
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { TunnelHttp.httpsGet(host, path, vpn.socksPort, vpn.socksUser, vpn.socksPass) }
            }
            checkResult = r.fold({ format(it) }, { "Ошибка: ${it.message ?: it.javaClass.simpleName}" })
            busy = false
        }
    }

    fun openUrl(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { toast("Не найден браузер") }
    }

    fun importClipboard() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
        val p = ProxyParser.parse(text)
        if (p == null) {
            toast("В буфере нет поддерживаемой ссылки (ss/vmess/vless/trojan/socks/http/tg://proxy)")
        } else {
            repo.upsert(p)
            repo.select(p.id)
            toast("Добавлен профиль: ${p.title}")
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(12.dp))
        ConnectButton(state = vpn.state, active = vpn.active, onClick = onToggle)
        Spacer(Modifier.height(16.dp))

        Text(
            text = when (vpn.state) {
                VpnState.DISCONNECTED -> "Отключено"
                VpnState.CONNECTING -> "Подключение…"
                VpnState.CONNECTED -> "Подключено"
                VpnState.ERROR -> "Ошибка"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = statusColor(vpn.state),
        )
        if (vpn.message.isNotBlank()) {
            Text(vpn.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        }
        if (vpn.state == VpnState.CONNECTED) {
            Text(
                "${formatDuration(now - vpn.startTime)}   ↑ ${formatBytes(vpn.up)}   ↓ ${formatBytes(vpn.down)}",
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp),
            )
        }

        Spacer(Modifier.height(20.dp))
        Card(
            modifier = Modifier.fillMaxWidth().clickable(enabled = !vpn.active) { showSheet = true },
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("Профиль", style = MaterialTheme.typography.labelMedium)
                if (selected == null) {
                    Text("Не выбран — нажмите, чтобы выбрать или добавьте на вкладке «Профили»")
                } else {
                    Text(selected.title, style = MaterialTheme.typography.titleMedium)
                    Text(selected.summary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AssistChip(onClick = { importClipboard() }, label = { Text("Импорт из буфера") })
            AssistChip(
                onClick = { if (!busy) runCheck("api.ipify.org", "/") { "Внешний IP (через прокси): $it" } },
                label = { Text("Проверить соединение") },
            )
            AssistChip(
                onClick = {
                    if (!busy) runCheck("1.1.1.1", "/cdn-cgi/trace") { body ->
                        val m = body.lines().mapNotNull { l -> l.split("=", limit = 2).takeIf { it.size == 2 } }
                            .associate { it[0] to it[1] }
                        "Трасса через туннель: IP ${m["ip"] ?: "?"}, страна ${m["loc"] ?: "?"}, " +
                            "WARP ${m["warp"] ?: "?"}. Запрос ушёл через прокси, а не напрямую."
                    }
                },
                label = { Text("Проверить DNS/утечку") },
            )
            selected?.takeIf { it.type == ProxyType.MTPROTO }?.let { mt ->
                AssistChip(onClick = {
                    if (!TelegramProxyApplier.apply(ctx, mt)) toast("Telegram не найден")
                }, label = { Text("Применить в Telegram") })
            }
        }

        checkResult?.let {
            Spacer(Modifier.height(8.dp))
            Card(Modifier.fillMaxWidth()) { Text(it, Modifier.padding(16.dp)) }
        }

        Spacer(Modifier.height(16.dp))
        Text("Быстрый тест (откроется в браузере, трафик идёт через туннель)", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            AssistChip(onClick = { openUrl("https://chatgpt.com") }, label = { Text("Открыть ChatGPT") })
            AssistChip(onClick = { openUrl("https://claude.ai") }, label = { Text("Открыть Claude") })
            AssistChip(onClick = { openUrl("https://youtube.com") }, label = { Text("Открыть YouTube") })
        }
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }, sheetState = rememberModalBottomSheetState()) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
                Text("Выбор профиля", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                if (profiles.isEmpty()) Text("Профилей нет. Добавьте их на вкладке «Профили».")
                profiles.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { repo.select(p.id); showSheet = false }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(p.title, style = MaterialTheme.typography.titleMedium)
                            Text(p.summary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (p.id == selectedId) Text("✓")
                    }
                }
            }
        }
    }
}
