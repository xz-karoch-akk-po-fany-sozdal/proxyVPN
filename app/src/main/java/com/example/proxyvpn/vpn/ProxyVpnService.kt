package com.example.proxyvpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.proxyvpn.MainActivity
import com.example.proxyvpn.R
import com.example.proxyvpn.data.ServiceLog
import com.example.proxyvpn.proxy.ProxyProfile
import com.example.proxyvpn.proxy.SingBoxBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class VpnState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

/**
 * Работает в отдельном процессе ":vpn". Пока VPN выключен — процесса нет вообще.
 * Цепочка: TUN (0.0.0.0/0 и ::/0) -> hev-socks5-tunnel (в этом процессе) -> sing-box (дочерний процесс) -> прокси.
 *
 * Kill switch: TUN остаётся поднятым, пока сервис жив. Если sing-box/tun2socks упали, пакеты
 * просто не уходят никуда (прямого маршрута нет), а в UI показывается ошибка. Для защиты от утечек при
 * полном убийстве сервиса системой включите в Android "Постоянный VPN" + "Блокировать соединения без VPN".
 */
class ProxyVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.example.proxyvpn.START"
        const val ACTION_STOP = "com.example.proxyvpn.STOP"          // startService, из уведомления
        const val ACTION_STOP_REQ = "com.example.proxyvpn.STOP_REQ"   // broadcast, из UI
        const val ACTION_QUERY = "com.example.proxyvpn.QUERY"         // broadcast, из UI
        const val ACTION_STATUS = "com.example.proxyvpn.STATUS"       // broadcast, в UI
        const val EXTRA_PROFILE = "profile"
        const val EXTRA_CONFIG = "config"

        const val MTU = 1500
        const val TUN_ADDR4 = "198.18.0.1"
        const val TUN_ADDR6 = "fc00::1"
        private const val CHANNEL = "vpn"
        private const val NOTIF_ID = 1
    }

    private var scope: CoroutineScope? = null
    private var tun: ParcelFileDescriptor? = null
    private var bridge: SingBoxBridge? = null
    private var engine: Tun2SocksEngine? = null
    private var handle: SingBoxBridge.Handle? = null
    private var cleanupThread: Thread? = null

    @Volatile private var started = false
    @Volatile private var stopping = false
    @Volatile private var state = VpnState.DISCONNECTED
    @Volatile private var message = ""
    @Volatile private var startTime = 0L
    @Volatile private var up = 0L
    @Volatile private var down = 0L

    private val control = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACTION_STOP_REQ -> shutdown(VpnState.DISCONNECTED, "")
                ACTION_QUERY -> sendStatus(active = !stopping)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val f = IntentFilter().apply { addAction(ACTION_STOP_REQ); addAction(ACTION_QUERY) }
        ContextCompat.registerReceiver(this, control, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForeground нужно вызвать в течение 5 секунд после startForegroundService
        startForegroundCompat(buildNotification("Подключение…"))

        if (intent?.action == ACTION_STOP) {
            shutdown(VpnState.DISCONNECTED, "")
            return START_NOT_STICKY
        }
        val profJson = intent?.getStringExtra(EXTRA_PROFILE)
        if (started || profJson == null) {
            if (!started) shutdown(VpnState.DISCONNECTED, "")
            return START_NOT_STICKY
        }
        started = true
        val profile = ProxyProfile.fromJson(JSONObject(profJson))
        val cfg = VpnConfig.fromJson(JSONObject(intent.getStringExtra(EXTRA_CONFIG) ?: "{}"))
        connect(profile, cfg)
        return START_NOT_STICKY // никаких авто-перезапусков
    }

    private fun connect(profile: ProxyProfile, cfg: VpnConfig) {
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sc
        sc.launch {
            try {
                setState(VpnState.CONNECTING, "Запуск ядра…")
                val b = SingBoxBridge(applicationContext)
                bridge = b
                val h = b.start(profile, cfg)
                handle = h

                setState(VpnState.CONNECTING, "Создание туннеля…")
                val pfd = buildTun(cfg) ?: throw IllegalStateException("Система не создала TUN (разрешение VPN отозвано?)")
                tun = pfd

                val e = Tun2SocksEngine(applicationContext)
                engine = e
                e.start(pfd.fd, h, cfg.ipv6)

                startTime = System.currentTimeMillis()
                setState(VpnState.CONNECTED, "")
                ServiceLog.log(this@ProxyVpnService, "I", "VPN подключён")

                var broken = false
                while (isActive) {
                    delay(1000)
                    val st = e.stats()
                    up = st.getOrElse(1) { 0L }
                    down = st.getOrElse(3) { 0L }
                    if (!broken && (!b.isAlive() || !e.isRunning())) {
                        broken = true
                        ServiceLog.log(this@ProxyVpnService, "E", "ядро или tun2socks остановились; TUN удерживается (kill switch)")
                        setState(VpnState.ERROR, "Прокси-ядро остановилось. Трафик заблокирован (kill switch). Отключите и подключитесь снова.")
                    } else {
                        sendStatus(active = true)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                ServiceLog.log(this@ProxyVpnService, "E", "ошибка подключения: ${t.javaClass.simpleName}: ${t.message}")
                shutdown(VpnState.ERROR, t.message ?: t.javaClass.simpleName)
            }
        }
    }

    private fun buildTun(cfg: VpnConfig): ParcelFileDescriptor? {
        val b = Builder()
            .setSession("ProxyVPN")
            .setMtu(MTU)
            .addAddress(TUN_ADDR4, 32)
            .addRoute("0.0.0.0", 0)
            // IPv6: маршрут ::/0 всегда внутри туннеля. Если IPv6 выключен в настройках, tun2socks
            // не обрабатывает v6-пакеты и они отбрасываются — обхода нет.
            .addAddress(TUN_ADDR6, 128)
            .addRoute("::", 0)
            .addDnsServer(cfg.safeDns)
            .setBlocking(true)

        // Само приложение (и дочерний sing-box) исключаем, иначе их соединения с прокси зациклятся в TUN
        b.addDisallowedApplication(packageName)
        if (cfg.splitEnabled) {
            for (pkg in cfg.bypassApps) runCatching { b.addDisallowedApplication(pkg) }
        }
        return b.establish()
    }

    // ---------- состояние / уведомление ----------

    private fun setState(s: VpnState, msg: String) {
        state = s
        message = msg
        sendStatus(active = true)
        val text = when (s) {
            VpnState.CONNECTED -> "Подключено — весь трафик через прокси"
            VpnState.ERROR -> "Ошибка: трафик заблокирован"
            else -> msg.ifBlank { "Подключение…" }
        }
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
        }
    }

    private fun sendStatus(active: Boolean) {
        val h = handle
        val i = Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra("state", state.name)
            .putExtra("message", message)
            .putExtra("startTime", startTime)
            .putExtra("up", up)
            .putExtra("down", down)
            .putExtra("active", active)
            .putExtra("port", h?.port ?: 0)
            .putExtra("user", h?.user ?: "")
            .putExtra("pass", h?.pass ?: "")
        sendBroadcast(i)
    }

    private fun buildNotification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "VPN", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
            )
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ProxyVpnService::class.java).setAction(ACTION_STOP), flags
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle("ProxyVPN")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Отключить", stop)
            .build()
    }

    private fun startForegroundCompat(n: Notification) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    // ---------- остановка ----------

    private fun cleanup() {
        scope?.cancel(); scope = null
        runCatching { engine?.stop() }; engine = null
        runCatching { tun?.close() }; tun = null
        runCatching { bridge?.stop() }; bridge = null
        handle = null
    }

    private fun shutdown(finalState: VpnState, msg: String) {
        synchronized(this) {
            if (stopping) return
            stopping = true
        }
        val t = Thread {
            cleanup()
            state = finalState
            message = msg
            startTime = 0L
            sendStatus(active = false)
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
        cleanupThread = t
        t.start()
    }

    override fun onRevoke() {
        // пользователь отключил VPN в системе или включил другой
        shutdown(VpnState.DISCONNECTED, "VPN отключён системой")
    }

    override fun onDestroy() {
        runCatching { cleanupThread?.join(4000) }
        cleanup()
        runCatching { unregisterReceiver(control) }
        super.onDestroy()
        // Ничего не должно висеть в памяти: добиваем процесс :vpn
        Process.killProcess(Process.myPid())
    }
}
