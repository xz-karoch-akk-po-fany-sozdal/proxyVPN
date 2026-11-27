package com.example.proxyvpn.vpn

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.proxyvpn.proxy.ProxyProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VpnUiState(
    val state: VpnState = VpnState.DISCONNECTED,
    val message: String = "",
    val active: Boolean = false, // сервис :vpn сейчас существует
    val startTime: Long = 0L,
    val up: Long = 0L,
    val down: Long = 0L,
    val socksPort: Int = 0,
    val socksUser: String = "",
    val socksPass: String = "",
)

/**
 * UI-сторона. Сервис живёт в другом процессе, поэтому состояние приходит broadcast-ами
 * (только внутри приложения). Если сервиса нет — ответа нет, и состояние остаётся "отключено".
 */
object VpnController {
    private val _state = MutableStateFlow(VpnUiState())
    val state: StateFlow<VpnUiState> = _state

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watchdog: Job? = null
    private var lastSeen = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == ProxyVpnService.ACTION_STATUS) apply(i)
        }
    }

    fun init(app: Application) {
        ContextCompat.registerReceiver(
            app, receiver, IntentFilter(ProxyVpnService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        query(app)
    }

    fun query(ctx: Context) {
        ctx.sendBroadcast(Intent(ProxyVpnService.ACTION_QUERY).setPackage(ctx.packageName))
    }

    fun isActive(): Boolean = _state.value.active

    fun connect(ctx: Context, profile: ProxyProfile, cfg: VpnConfig) {
        lastSeen = SystemClock.elapsedRealtime()
        _state.value = VpnUiState(state = VpnState.CONNECTING, message = "Запуск…", active = true)
        ensureWatchdog()
        val i = Intent(ctx, ProxyVpnService::class.java)
            .setAction(ProxyVpnService.ACTION_START)
            .putExtra(ProxyVpnService.EXTRA_PROFILE, profile.toJson().toString())
            .putExtra(ProxyVpnService.EXTRA_CONFIG, cfg.toJson().toString())
        ctx.startForegroundService(i)
    }

    fun disconnect(ctx: Context) {
        _state.update { it.copy(message = "Отключение…") }
        ctx.sendBroadcast(Intent(ProxyVpnService.ACTION_STOP_REQ).setPackage(ctx.packageName))
    }

    private fun apply(i: Intent) {
        val st = runCatching { VpnState.valueOf(i.getStringExtra("state") ?: "") }.getOrDefault(VpnState.DISCONNECTED)
        val active = i.getBooleanExtra("active", false)
        lastSeen = SystemClock.elapsedRealtime()
        _state.value = VpnUiState(
            state = st,
            message = i.getStringExtra("message").orEmpty(),
            active = active,
            startTime = i.getLongExtra("startTime", 0L),
            up = i.getLongExtra("up", 0L),
            down = i.getLongExtra("down", 0L),
            socksPort = i.getIntExtra("port", 0),
            socksUser = i.getStringExtra("user").orEmpty(),
            socksPass = i.getStringExtra("pass").orEmpty(),
        )
        if (active) ensureWatchdog() else watchdog?.cancel()
    }

    /** Если сервис перестал присылать пульс (процесс убит) — считаем VPN выключенным. Работает только пока VPN активен. */
    private fun ensureWatchdog() {
        if (watchdog?.isActive == true) return
        watchdog = scope.launch {
            while (true) {
                delay(2000)
                val cur = _state.value
                if (!cur.active) break
                val limit = if (cur.state == VpnState.CONNECTING) 15_000 else 6_000
                if (SystemClock.elapsedRealtime() - lastSeen > limit) {
                    _state.value = VpnUiState(
                        state = if (cur.state == VpnState.CONNECTING) VpnState.ERROR else VpnState.DISCONNECTED,
                        message = if (cur.state == VpnState.CONNECTING) "Сервис VPN не ответил" else "Связь с сервисом потеряна",
                    )
                    break
                }
            }
        }
    }
}
