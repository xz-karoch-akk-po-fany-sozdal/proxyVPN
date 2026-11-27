package com.example.proxyvpn.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.proxyvpn.App
import com.example.proxyvpn.data.ServiceLog
import com.example.proxyvpn.ui.components.ChipRow
import com.example.proxyvpn.ui.components.Field
import com.example.proxyvpn.vpn.VpnController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val repo = App.repo
    val cfg by repo.settings.collectAsState()
    val vpn by VpnController.state.collectAsState()
    var showPicker by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }

    fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(repo.exportJson().toByteArray()) }
            toast("Профили экспортированы (файл содержит пароли в открытом виде!)")
        }.onFailure { toast("Ошибка экспорта") }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            toast("Импортировано профилей: ${repo.importJson(text)}")
        }.onFailure { toast("Не удалось прочитать файл профилей") }
    }

    if (showPicker) {
        AppPicker(selected = cfg.bypassApps, onDone = { set ->
            repo.updateSettings { it.copy(bypassApps = set) }
            showPicker = false
        })
        return
    }
    if (showLog) {
        BackHandler { showLog = false }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text("Служебный лог", style = MaterialTheme.typography.headlineSmall)
            Text(ServiceLog.read(ctx).ifBlank { "(пусто)" }, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { showLog = false }, modifier = Modifier.padding(top = 12.dp)) { Text("Назад") }
        }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (vpn.active) Text("Изменения применятся при следующем подключении.", style = MaterialTheme.typography.bodySmall)

        Text("Тема", style = MaterialTheme.typography.titleMedium)
        ChipRow(listOf("system" to "Системная", "light" to "Светлая", "dark" to "Тёмная"), cfg.theme) { v ->
            repo.updateSettings { it.copy(theme = v) }
        }

        HorizontalDivider()
        Text("Сеть", style = MaterialTheme.typography.titleMedium)
        Field("DNS (IPv4). Запросы идут через прокси", cfg.dns, { v -> repo.updateSettings { it.copy(dns = v.trim()) } }, KeyboardType.Uri)
        SwitchRow("IPv6 через туннель", "Выключено: IPv6-пакеты блокируются (утечки нет)", cfg.ipv6) { v ->
            repo.updateSettings { it.copy(ipv6 = v) }
        }
        SwitchRow("Блокировать QUIC (UDP/443)", "Браузеры откатятся на TCP/HTTP2 — стабильнее через прокси", cfg.blockQuic) { v ->
            repo.updateSettings { it.copy(blockQuic = v) }
        }

        HorizontalDivider()
        Text("Раздельное туннелирование", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
            "Часть приложений — мимо VPN",
            "По умолчанию выключено: ВСЕ приложения идут через прокси",
            cfg.splitEnabled,
        ) { v -> repo.updateSettings { it.copy(splitEnabled = v) } }
        if (cfg.splitEnabled) {
            Text("Выбрано приложений в обход VPN: ${cfg.bypassApps.size}")
            Button(onClick = { showPicker = true }) { Text("Выбрать приложения") }
        }

        HorizontalDivider()
        Text("Профили", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { exportLauncher.launch("proxyvpn-profiles.json") }) { Text("Экспорт JSON") }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Импорт JSON") }
        }

        HorizontalDivider()
        Text("Логи", style = MaterialTheme.typography.titleMedium)
        Text("Только служебные события (подключение/ошибки). Адреса и трафик не пишутся; лимит 64 КБ, автоочистка через 7 дней.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showLog = true }) { Text("Показать") }
            OutlinedButton(onClick = { ServiceLog.clear(ctx); toast("Логи очищены") }) { Text("Очистить") }
        }

        HorizontalDivider()
        Text("О приложении", style = MaterialTheme.typography.titleMedium)
        Text(
            "ProxyVPN. Открытый код, без телеметрии и рекламы. Ядро: sing-box, tun2socks: hev-socks5-tunnel. " +
                "Автозапуск при загрузке не реализован намеренно: VPN стартует только по кнопке.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private data class AppEntry(val label: String, val pkg: String)

@Composable
private fun AppPicker(selected: Set<String>, onDone: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var sel by remember { mutableStateOf(selected) }
    BackHandler { onDone(sel) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) { loadLauncherApps(ctx) }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            "Выбранные приложения пойдут напрямую, мимо VPN",
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp),
        )
        val list = apps
        if (list == null) {
            Text("Загрузка…", Modifier.padding(16.dp))
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(list, key = { it.pkg }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            sel = if (a.pkg in sel) sel - a.pkg else sel + a.pkg
                        }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = a.pkg in sel, onCheckedChange = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(a.label)
                            Text(a.pkg, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        Button(onClick = { onDone(sel) }, modifier = Modifier.padding(16.dp)) { Text("Готово") }
    }
}

private fun loadLauncherApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}
