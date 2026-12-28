package io.github.lovest20018.fanqiehook

import android.app.Application
import android.widget.Toast
import java.util.concurrent.Executors
import android.os.Handler
import android.os.Looper
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

/**
 * 模块侧 Application：监听 LSPosed Service 绑定，向 [SettingsActivity] 提供远程配置读写句柄。
 */
class ModuleSettingsApp : Application(), XposedServiceHelper.OnServiceListener {

    interface Observer {
        fun onServiceStateChanged(service: XposedService?, values: Map<String, Boolean>?, saving: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor()
    private var store: SettingsStore? = null
    private var pending: Map<String, Boolean>? = null
    private var activeService: XposedService? = null
    private var observer: Observer? = null

    override fun onCreate() {
        super.onCreate()
        XposedServiceHelper.registerListener(this)
    }

    fun observe(next: Observer?) {
        observer = next
        if (next != null && store == null) connect()
        notifyObserver()
    }

    override fun onServiceBind(service: XposedService) {
        mainHandler.post {
            if (activeService !== service) {
                activeService = service
                store = null
                pending = null
            }
            connect()
            notifyObserver()
        }
    }

    override fun onServiceDied(service: XposedService) {
        mainHandler.post {
            if (activeService === service) {
                activeService = null
                store = null
                pending = null
                notifyObserver()
            }
        }
    }

    private fun connect() {
        val service = activeService ?: return
        if (store == null) store = runCatching {
            SettingsStore(service.getRemotePreferences(ModuleConfig.PREF_FILE))
        }.getOrNull()
    }

    fun save(changes: Map<String, Boolean>, reset: Boolean = false) {
        val target = store
        if (target == null || pending != null) {
            notifyObserver()
            return
        }
        pending = target.confirmed + changes
        notifyObserver()
        writer.execute {
            val ok = target.save(changes)
            mainHandler.post {
                if (store !== target) return@post
                pending = null
                val message = when {
                    !ok -> "保存未确认，已显示上次保存的设置，请重试"
                    reset -> runCatching {
                        LauncherIcon.setHidden(this, false)
                        "已恢复默认设置和桌面图标，请重启番茄小说"
                    }.getOrDefault("开关已重置，桌面图标恢复失败，请单独重试")
                    else -> null
                }
                notifyObserver()
                if (message != null) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun notifyObserver() {
        observer?.onServiceStateChanged(activeService, pending ?: store?.confirmed, pending != null)
    }
}
