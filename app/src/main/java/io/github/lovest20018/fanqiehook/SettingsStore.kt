package io.github.lovest20018.fanqiehook

import android.content.SharedPreferences

/** 仅在收到框架成功响应后更新快照。RemotePreferences 在发送前就会改变自身缓存。 */
internal class SettingsStore(private val prefs: SharedPreferences) {
    @Volatile
    var confirmed = ModuleConfig.DEFAULTS.mapValues { (key, fallback) -> prefs.getBoolean(key, fallback) }
        private set

    fun save(changes: Map<String, Boolean>): Boolean = runCatching {
        val editor = prefs.edit()
        for ((key, value) in changes) editor.putBoolean(key, value)
        if (!editor.commit()) return false
        confirmed = confirmed + changes
        true
    }.getOrDefault(false)
}
