package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleLog
import java.lang.reflect.Field

internal object MallChannelFilter {
    private const val OWNER = "com.dragon.read.model.BookMallDefaultTabData"
    private const val TAB = "com.dragon.read.feed.bookmall.subtab.model.BookMallTabData"
    private const val TAB_TYPE_ENUM = "com.dragon.read.pbrpc.BookstoreTabType"
    private val MALL_TAB_ENUM_NAMES = setOf("ecom_book", "hongguo_ecom_mall")

    fun install(hooks: HookManager, resolver: ClassResolver, log: ModuleLog) {
        val id = "purify-bookmall-shop-channel"
        val tabClass = resolver.findClass(TAB)
        val name = runCatching { tabClass?.getField("tabName") }.getOrNull()
        if (name == null || name.type != String::class.java) {
            hooks.reportLoss(id, "BookMallTabData.tabName missing")
            return
        }
        val typeField = runCatching { tabClass?.getField("tabType") }.getOrNull()
            ?.takeIf { it.type == Integer.TYPE }
        val blockedTypes = resolveBlockedTabTypes(resolver)
        val method = resolver.findMethodBySignature(OWNER, "void", "int", "java.util.List")
            ?.takeIf { it.declaringClass.name == OWNER }
        hooks.install(id, method, deoptimize = true, requireVoid = true) { chain ->
            val tabs = chain.args[1] as? List<*> ?: return@install chain.proceed()
            val result = filter(tabs, chain.args[0] as Int, name, typeField, blockedTypes)
                ?: return@install chain.proceed()
            log.info("hidden bookmall shop channel")
            chain.proceed(arrayOf(result.first, result.second))
        }
    }

    private fun resolveBlockedTabTypes(resolver: ClassResolver): Set<Int> {
        val enumClass = resolver.findClass(TAB_TYPE_ENUM) ?: return emptySet()
        val valueField = runCatching { enumClass.getField("value") }.getOrNull()
            ?.takeIf { it.type == Integer.TYPE } ?: return emptySet()
        return MALL_TAB_ENUM_NAMES.mapNotNull { enumName ->
            runCatching {
                val constant = enumClass.getField(enumName).get(null)
                if (constant != null) valueField.getInt(constant) else null
            }.getOrNull()
        }.toSet()
    }

    // 只替换展示列表。原始响应、缓存和宿主传入的列表都保持原样。
    // 允许其他非商城频道（如纯图标频道）的 tabName 为空，不因此中止过滤。
    fun filter(
        tabs: List<*>,
        selected: Int,
        name: Field,
        type: Field? = null,
        blockedTypes: Set<Int> = emptySet(),
    ): Pair<Int, List<*>>? {
        val kept = ArrayList<Any?>(tabs.size)
        var index = 0
        for ((i, tab) in tabs.withIndex()) {
            if (!name.declaringClass.isInstance(tab)) return null
            val byType = type != null && blockedTypes.isNotEmpty() &&
                runCatching { type.getInt(tab) }.getOrNull() in blockedTypes
            val title = runCatching { name.get(tab) as? String }.getOrNull()
            if (byType || title?.trim() == "商城") continue
            if (i == selected) index = kept.size
            kept.add(tab)
        }
        if (kept.isEmpty() || kept.size == tabs.size) return null
        return index to kept
    }
}
