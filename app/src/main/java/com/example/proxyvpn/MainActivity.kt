package com.example.proxyvpn

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.proxyvpn.proxy.ProxyType
import com.example.proxyvpn.ui.AppRoot
import com.example.proxyvpn.ui.theme.ProxyVpnTheme
import com.example.proxyvpn.vpn.VpnController

class MainActivity : ComponentActivity() {

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) startVpn() else toast("Без разрешения VPN подключиться нельзя")
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        requestVpnAndStart() // уведомление желательно, но не обязательно
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val cfg by App.repo.settings.collectAsState()
            ProxyVpnTheme(cfg.theme) {
                AppRoot(onToggle = ::toggle)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        VpnController.query(this)
    }

    private fun toggle() {
        if (VpnController.isActive()) {
            VpnController.disconnect(this)
            return
        }
        val p = App.repo.selected()
        when {
            p == null -> toast("Сначала добавьте и выберите профиль")
            p.type == ProxyType.MTPROTO ->
                toast("MTProto работает только внутри Telegram: нажмите «Применить в Telegram»")
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> requestVpnAndStart()
        }
    }

    private fun requestVpnAndStart() {
        val i = VpnService.prepare(this)
        if (i != null) vpnPermission.launch(i) else startVpn()
    }

    private fun startVpn() {
        val p = App.repo.selected() ?: return
        VpnController.connect(this, p, App.repo.settings.value)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        super.onDestroy()
        // VPN выключен и приложение закрыто — не оставляем процесс в памяти
        if (isFinishing && !VpnController.isActive()) Process.killProcess(Process.myPid())
    }
}
