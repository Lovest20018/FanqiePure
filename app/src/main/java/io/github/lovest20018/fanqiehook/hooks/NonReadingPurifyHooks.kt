package io.github.lovest20018.fanqiehook.hooks

import android.view.View
import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import io.github.lovest20018.fanqiehook.ModuleLog
import java.lang.reflect.Method

/**
 * 番茄小说非阅读区深度净化 hooks（均受 [ModuleConfig] 设置页开关控制）。
 *
 * 覆盖模块（均已在 7.4.9.32 DEX 核验）：
 *  1. 底部导航栏精简（基于 `BottomTabBarLayout` + `BottomTabBarItemType` 枚举，零混淆资源 ID 依赖）
 *  2. 版本更新弹窗与强制更新检查拦截（`UpdateManager`）
 *  3. 书架顶部广告/活动 Banner 与下方推荐瀑布流关闭
 *  4. 书城悬浮挂件 / 小游戏激励浮球 / Lynx 挂件拦截
 *  5. 「我的」页推广板块（任务条 / 直播分发 / VIP 横幅 / 底部推荐瀑布流）净化
 *  6. 搜索页 AI 入口与搜索结果 VIP 推广卡片净化
 *  7. 阅读器内非阅读金币进度条隐藏
 */
class NonReadingPurifyHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val log: ModuleLog,
    private val flags: Flags,
) {

    fun installAll() {
        installBottomTabPurify()
        installUpdateBlocker()
        installBookshelfPurify()
        installPendantPurify()
        installMineAndSsConfigPurify()
        installSearchPurify()
        installReaderNonReadingPurify()
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. 底部导航栏精简（动态定位 BottomTabBarLayout 添加 Tab 入口 + 按枚举类型过滤）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installBottomTabPurify() {
        val hiddenTypes = buildSet {
            if (flags.enabled(ModuleConfig.TAB_HIDE_MALL)) add("ShopMall")
            if (flags.enabled(ModuleConfig.TAB_HIDE_WELFARE)) add("LuckyBenefit")
            if (flags.enabled(ModuleConfig.TAB_HIDE_SERIES)) add("VideoSeriesFeedTab")
            if (flags.enabled(ModuleConfig.TAB_HIDE_COMMUNITY)) {
                add("Community")
                add("UgcTab")
            }
            if (flags.enabled(ModuleConfig.TAB_HIDE_CATEGORY)) add("BookCategory")
        }
        if (hiddenTypes.isEmpty()) return

        val layoutCls = resolver.findClass("com.dragon.read.widget.BottomTabBarLayout") ?: return
        val itemTypeCls = resolver.findClass("com.dragon.read.rpc.model.BottomTabBarItemType") ?: return

        // 在 BottomTabBarLayout 上动态定位唯一的 1-arg void 方法，其参数接口同时声明
        // `getView() -> View` 和返回 `BottomTabBarItemType` 的无参方法（7.4.9.32 为 t3(px7.h)）。
        var addTabMethod: Method? = null
        var getTypeMethod: Method? = null
        for (m in layoutCls.declaredMethods) {
            if (m.isSynthetic || m.parameterCount != 1 || m.returnType != java.lang.Void.TYPE) continue
            val paramCls = m.parameterTypes[0]
            val hasGetView = runCatching {
                paramCls.methods.any { it.name == "getView" && it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType) }
            }.getOrDefault(false)
            if (!hasGetView) continue
            val typeGetter = runCatching {
                paramCls.methods.firstOrNull { it.parameterCount == 0 && it.returnType == itemTypeCls }
            }.getOrNull()
            if (typeGetter != null) {
                addTabMethod = m.apply { isAccessible = true }
                getTypeMethod = typeGetter.apply { isAccessible = true }
                break
            }
        }

        if (addTabMethod == null || getTypeMethod == null) {
            hooks.reportLoss("purify-bottom-tabs", "BottomTabBarLayout addTab method not found")
            return
        }

        val getter = getTypeMethod
        hooks.install(
            id = "purify-bottom-tabs",
            requireVoid = true,
            method = addTabMethod,
            deoptimize = true,
            body = { chain ->
                val tabObj = chain.args.firstOrNull()
                val enumName = tabObj?.let {
                    runCatching { (getter.invoke(it) as? Enum<*>)?.name }.getOrNull()
                }
                if (enumName != null && enumName !in PROTECTED_TABS && enumName in hiddenTypes) {
                    log.info("hidden bottom tab: $enumName")
                    null
                } else {
                    chain.proceed()
                }
            }
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. 版本更新弹窗与强制更新检查拦截（UpdateManager）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installUpdateBlocker() {
        if (!flags.enabled(ModuleConfig.POP_BLOCK_UPDATE)) return
        val cls = "com.dragon.read.component.biz.impl.update.UpdateManager"

        hooks.replaceBooleanFalse(
            id = "purify-update-check-force",
            method = resolver.findMethodBySignature(
                cls, "boolean", "com.ss.android.update.OnUpdateStatusChangedListener"
            ),
            deoptimize = true,
            knownMissingOnMiss = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-update-should-show",
            method = resolver.findMethodBySignature(
                cls, "boolean", "com.dragon.read.pop.IProperties"
            ),
            deoptimize = true,
            knownMissingOnMiss = true,
        )
        hooks.install(
            id = "purify-update-dialog-null",
            method = resolver.findMethodBySignature(
                cls, "com.dragon.read.widget.dialog.DialogBase"
            ),
            deoptimize = true,
            body = { null },
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. 书架顶部广告 / 活动 Banner 阻断（NsBookshelfImpl#refreshBanner）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installBookshelfPurify() {
        if (!flags.enabled(ModuleConfig.UI_BOOKSHELF_BANNER)) return
        val completableCls = resolver.findClass("io.reactivex.Completable")
        val completeMethod = runCatching {
            completableCls?.getMethod("complete")
        }.getOrNull()

        hooks.install(
            id = "purify-bookshelf-banner-refresh",
            method = resolver.findMethod(
                "com.dragon.read.component.biz.impl.NsBookshelfImpl",
                "refreshBanner",
                "com.dragon.read.rpc.model.GetBookShelfBannerRequest"
            ),
            deoptimize = true,
            body = { chain ->
                val empty = completeMethod?.let { runCatching { it.invoke(null) }.getOrNull() }
                empty ?: chain.proceed()
            }
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. 书城悬浮挂件 / 小游戏激励浮球 / Lynx 浮窗拦截
    // ─────────────────────────────────────────────────────────────────────────

    private fun installPendantPurify() {
        if (!flags.enabled(ModuleConfig.UI_BOOKMALL_PENDANT)) return

        hooks.install(
            id = "purify-lynx-pendant-open",
            requireVoid = true,
            method = resolver.findUniqueMethodByArityAndReturn(
                "com.dragon.read.widget.lynxpendant.OpenLynxPendantAction",
                arity = 2,
                returnTypeName = "void",
                methodName = "c"
            ),
            deoptimize = true,
            body = { /* no-op */ },
        )
        val gamePendant =
            "com.dragon.read.component.biz.impl.gamecenter.pendant.GameCenterIncentivePendantHostBinding"
        hooks.install(
            id = "purify-game-pendant-resume",
            requireVoid = true,
            method = resolver.findMethod(gamePendant, "c"),
            deoptimize = true,
            body = { /* no-op */ },
        )
        hooks.install(
            id = "purify-game-pendant-attach",
            requireVoid = true,
            method = resolver.findMethod(gamePendant, "f"),
            deoptimize = true,
            body = { /* no-op */ },
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. 「我的」页 & 书架推荐流配置拦截（SettingsManager Impl + SsConfigMgr 兜底）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installMineAndSsConfigPurify() {
        val hideBookshelfFeed = flags.enabled(ModuleConfig.UI_BOOKSHELF_FEED)
        val purifyMine = flags.enabled(ModuleConfig.UI_MINE_PURIFY)
        val hideMineFeed = flags.enabled(ModuleConfig.UI_MINE_FEED)
        if (!hideBookshelfFeed && !purifyMine && !hideMineFeed) return

        // 直接挂各个 $$Impl#getConfig()
        if (hideBookshelfFeed) {
            hookConfigFieldMutation(
                id = "purify-bookshelf-recommend-feed",
                implClass = "com.dragon.read.base.ssconfig.template.IBookshelfRecommendFeedConfig\$\$Impl",
                fieldName = "recommendFeedEnabled",
                value = false,
            )
        }
        if (purifyMine) {
            hookConfigFieldMutation(
                id = "purify-mine-task-config",
                implClass = "com.dragon.read.base.ssconfig.settings.interfaces.IMineTabTaskConfig\$\$Impl",
                fieldName = "isEnable",
                value = false,
            )
            hookConfigFieldMutation(
                id = "purify-mine-live-dispatch",
                implClass = "com.dragon.read.base.ssconfig.template.IMineTabDispatchLiveRoom\$\$Impl",
                fieldName = "useRecommend",
                value = false,
            )
            hookConfigFieldMutation(
                id = "purify-mine-vip-entrance",
                implClass = "com.dragon.read.base.ssconfig.model.IMineVipEntranceNative\$\$Impl",
                fieldName = "enableNative",
                value = false,
            )
        }
        if (hideMineFeed) {
            hookConfigFieldMutation(
                id = "purify-mine-staggered-feed",
                implClass = "com.dragon.read.base.ssconfig.template.IMineTabStaggeredFeed\$\$Impl",
                fieldName = "enable",
                value = java.lang.Boolean.FALSE,
            )
        }

        // 同时兜底 SsConfigMgr.getABValue(String, Object)：若宿主绕过 $$Impl 直接按 AB 键读取，
        // 统一改写返回的配置对象字段。
        val ssConfigMgr = resolver.findMethod(
            "com.dragon.read.base.ssconfig.SsConfigMgr",
            "getABValue",
            "String",
            "Object"
        )
        if (ssConfigMgr != null) {
            hooks.install(
                id = "purify-ssconfig-ab-override",
                method = ssConfigMgr,
                deoptimize = false,
                body = { chain ->
                    val res = chain.proceed() ?: return@install null
                    when (res.javaClass.name) {
                        "com.dragon.read.base.ssconfig.template.BookshelfRecommendFeedConfig" ->
                            if (hideBookshelfFeed) setFieldSafe(res, "recommendFeedEnabled", false)
                        "com.dragon.read.base.ssconfig.model.MineTabTaskConfig" ->
                            if (purifyMine) setFieldSafe(res, "isEnable", false)
                        "com.dragon.read.base.ssconfig.template.MineTabDispatchLiveRoom" ->
                            if (purifyMine) setFieldSafe(res, "useRecommend", false)
                        "com.dragon.read.base.ssconfig.model.MineVipEntranceNative" ->
                            if (purifyMine) setFieldSafe(res, "enableNative", false)
                        "com.dragon.read.base.ssconfig.template.MineTabStaggeredFeed" ->
                            if (hideMineFeed) setFieldSafe(res, "enable", java.lang.Boolean.FALSE)
                    }
                    res
                }
            )
        }
    }

    private fun hookConfigFieldMutation(
        id: String,
        implClass: String,
        fieldName: String,
        value: Any,
    ) {
        val m = resolver.findMethod(implClass, "getConfig") ?: return
        hooks.install(
            id = id,
            method = m,
            deoptimize = true,
            body = { chain ->
                val cfg = chain.proceed()
                if (cfg != null) setFieldSafe(cfg, fieldName, value)
                cfg
            }
        )
    }

    private fun setFieldSafe(target: Any, fieldName: String, value: Any) {
        runCatching {
            val f = target.javaClass.getDeclaredField(fieldName)
            f.isAccessible = true
            f.set(target, value)
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. 搜索页 AI 入口 & 搜索结果 VIP 推广卡片净化
    // ─────────────────────────────────────────────────────────────────────────

    private fun installSearchPurify() {
        if (!flags.enabled(ModuleConfig.UI_SEARCH_PURIFY)) return
        val searchActivity = "com.dragon.read.component.biz.impl.FanqieSearchActivity"

        hooks.replaceBooleanFalse(
            id = "purify-search-ai-float-button",
            deoptimize = true,
            method = resolver.findNoArgBooleanGetterReadingField(searchActivity, "showFloatButton"),
            knownMissingOnMiss = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-search-ai-banner-entry",
            deoptimize = true,
            method = resolver.findNoArgBooleanGetterReadingField(searchActivity, "entryInBanner"),
            knownMissingOnMiss = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-search-ai-box-entry",
            deoptimize = true,
            method = resolver.findNoArgBooleanGetterReadingField(searchActivity, "entryInSearchBox"),
            knownMissingOnMiss = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-search-vip-banner-card",
            deoptimize = true,
            method = resolver.findMethodIgnoringParams(
                "com.dragon.read.component.biz.impl.holder.VipSearchBannerAdapterCardProvider",
                "matches",
                "boolean"
            ),
            knownMissingOnMiss = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 7. 阅读器内非阅读金币进度浮条隐藏
    // ─────────────────────────────────────────────────────────────────────────

    private fun installReaderNonReadingPurify() {
        if (!flags.enabled(ModuleConfig.UI_READER_NON_READING)) return
        hooks.replaceBooleanFalse(
            id = "purify-reader-coin-progress",
            method = resolver.findMethod(
                "com.dragon.read.component.biz.impl.NsAdImpl",
                "isAdCoinRewardProgressNeedShow"
            ),
            deoptimize = true,
            knownMissingOnMiss = true,
        )
    }

    private companion object {
        /** 始终保留核心阅读导航，防止用户误关导致主界面无法操作。 */
        val PROTECTED_TABS = setOf("BookStore", "BookShelf", "MyProfile", "Novel")
    }
}
