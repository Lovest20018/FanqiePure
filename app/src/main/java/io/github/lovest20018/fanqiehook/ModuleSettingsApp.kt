package io.github.lovest20018.fanqiehook

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * 模块侧 Application：监听 LSPosed Service 绑定，向 [SettingsActivity] 提供远程配置读写句柄。
 */
class ModuleSettingsApp : Application(), XposedServiceHelper.OnServiceListener {

    interface Observer {
        fun onServiceStateChanged(service: XposedService?, preferences: SharedPreferences?)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeService: XposedService? = null
    private var observer: Observer? = null

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    fun observe(next: Observer?) {
        observer = next
        notifyObserver()
    }

    override fun onServiceBind(service: XposedService) {
        mainHandler.post {
            activeService = service
            notifyObserver()
        }
    }

    override fun onServiceDied(service: XposedService) {
        mainHandler.post {
            if (activeService === service) {
                activeService = null
                notifyObserver()
            }
        }
    }

    private fun notifyObserver() {
        val currentObserver = observer ?: return
        val service = activeService
        val prefs = if (service != null) {
            runCatching { service.getRemotePreferences(ModuleConfig.PREF_FILE) }.getOrNull()
        } else {
            null
        }
        currentObserver.onServiceStateChanged(service, prefs)
    }
}
