package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleLog
import java.lang.reflect.Field

internal object MallChannelFilter {
    private const val OWNER = "com.dragon.read.model.BookMallDefaultTabData"
    private const val TAB = "com.dragon.read.feed.bookmall.subtab.model.BookMallTabData"

    fun install(hooks: HookManager, resolver: ClassResolver, log: ModuleLog) {
        val id = "purify-bookmall-shop-channel"
        val name = runCatching { resolver.findClass(TAB)?.getField("tabName") }.getOrNull()
        if (name == null || name.type != String::class.java) {
            hooks.reportLoss(id, "BookMallTabData.tabName missing")
            return
        }
        val method = resolver.findMethod(OWNER, "a", "int", "java.util.List")
            ?.takeIf { it.declaringClass.name == OWNER }
        hooks.install(id, method, deoptimize = true, requireVoid = true) { chain ->
            val tabs = chain.args[1] as? List<*> ?: return@install chain.proceed()
            val result = filter(tabs, chain.args[0] as Int, name) ?: return@install chain.proceed()
            log.info("hidden bookmall shop channel")
            chain.proceed(arrayOf(result.first, result.second))
        }
    }

    // 只替换展示列表。原始响应、缓存和宿主传入的列表都保持原样。
    fun filter(tabs: List<*>, selected: Int, name: Field): Pair<Int, List<*>>? {
        val kept = ArrayList<Any?>(tabs.size)
        var index = 0
        for ((i, tab) in tabs.withIndex()) {
            if (!name.declaringClass.isInstance(tab)) return null
            val title = runCatching { name.get(tab) as? String }.getOrNull() ?: return null
            if (title.trim() == "商城") continue
            if (i == selected) index = kept.size
            kept.add(tab)
        }
        if (kept.isEmpty() || kept.size == tabs.size) return null
        return index to kept
    }
}
