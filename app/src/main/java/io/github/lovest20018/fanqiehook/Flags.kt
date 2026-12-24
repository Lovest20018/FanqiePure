package io.github.lovest20018.fanqiehook

import android.content.SharedPreferences
import java.io.File

/**
 * 统一配置读取层（宿主进程侧）。
 *
 * 优先级（高 → 低）：
 *  1. 宿主 cache 目录调试覆写文件 `<hostDataDir>/cache/fanqiehook.flags`（`key=0|1`），方便 adb 临时排查
 *  2. LSPosed API 102 远程配置 `getRemotePreferences("fanqie_settings")`（由模块设置页写入）
 *  3. [ModuleConfig.DEFAULTS] 内置默认值
 */
class Flags(
    private val hostDataDir: String?,
    private val remotePrefs: SharedPreferences? = null,
) {

    private val file: File? by lazy {
        hostDataDir?.let { File("$it/cache/fanqiehook.flags") }
    }

    @Volatile
    private var fileOverrides: Map<String, Boolean>? = null

    fun enabled(key: String): Boolean {
        val overrides = fileOverrides ?: reload()
        overrides[key]?.let { return it }
        // 兼容旧版 n8/n4/n9 调试键名
        LEGACY_ALIASES[key]?.let { legacy -> overrides[legacy]?.let { return it } }

        val prefs = remotePrefs
        if (prefs != null) {
            runCatching {
                if (prefs.contains(key)) {
                    return prefs.getBoolean(key, ModuleConfig.defaultOf(key))
                }
            }
        }
        return ModuleConfig.defaultOf(key)
    }

    @Synchronized
    fun reload(): Map<String, Boolean> {
        val f = file
        val parsed = if (f == null || !f.exists()) {
            emptyMap()
        } else {
            runCatching {
                f.readLines()
                    .map { it.substringBefore('#').trim() }
                    .filter { it.contains('=') }
                    .mapNotNull { line ->
                        val k = line.substringBefore('=').trim()
                        val v = line.substringAfter('=').trim()
                        if (k.isEmpty()) null else k to (v == "1" || v.equals("true", true))
                    }
                    .toMap()
            }.getOrElse { emptyMap() }
        }
        fileOverrides = parsed
        return parsed
    }

    private companion object {
        val LEGACY_ALIASES = mapOf(
            ModuleConfig.ADV_REWARD_TRACE to "n8.rewardTrace",
            ModuleConfig.ADV_NET_AUDIT to "n4.netAudit",
            ModuleConfig.ADV_HIDE_PACKAGES to "n9.hidePackages",
            ModuleConfig.ADV_LOG_EXEC to "n9.logExec",
            ModuleConfig.ADV_BLOCK_EXEC to "n9.blockExec",
        )
    }
}
