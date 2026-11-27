package com.example.proxyvpn

import android.app.Application
import android.os.Build
import com.example.proxyvpn.data.ProfileRepository
import com.example.proxyvpn.data.ServiceLog
import com.example.proxyvpn.vpn.VpnController
import java.io.File

class App : Application() {

    companion object {
        /** Инициализируется только в UI-процессе. */
        lateinit var repo: ProfileRepository
            private set
    }

    override fun onCreate() {
        super.onCreate()
        // В процессе ":vpn" ничего не инициализируем — он должен быть максимально лёгким
        if (processName() != packageName) return
        repo = ProfileRepository(this)
        ServiceLog.autoClean(this)
        VpnController.init(this)
    }

    private fun processName(): String =
        if (Build.VERSION.SDK_INT >= 28) getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trim('\u0000') }.getOrDefault(packageName)
}
