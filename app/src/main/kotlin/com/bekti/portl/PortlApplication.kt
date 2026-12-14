package com.bekti.portl

import android.app.Application
import android.os.Build
import com.bekti.portl.data.Vault
import com.bekti.portl.diag.Logger
import com.bekti.portl.diag.TunnelLog
import com.bekti.portl.vpn.TunnelController
import java.io.File

class PortlApplication : Application() {
    val vault by lazy { Vault(this) }
    val tunnels by lazy { TunnelController(this) }

    override fun onCreate() {
        super.onCreate()
        TunnelLog.start(File(filesDir, "logs"))
        val log = Logger("app")
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        log.info("start: Portl $version, Android SDK ${Build.VERSION.SDK_INT}, ${Build.MANUFACTURER} ${Build.MODEL}")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            TunnelLog.crash(thread, error)
            previous?.uncaughtException(thread, error)
        }
    }
}
