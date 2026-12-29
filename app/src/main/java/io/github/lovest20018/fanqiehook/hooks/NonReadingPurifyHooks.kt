package io.github.lovest20018.fanqiehook.hooks

import android.view.View
import android.view.ViewGroup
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
        installGoldCoinPendantPurify()
        installMineAndSsConfigPurify()
        installSearchPurify()
        installReaderNonReadingPurify()
        installReaderEndPagePurify()
    }

    /** 7.4.9.32 的书城、个人页和搜索分别创建发布入口。 */
    fun installEditorFloatFilter() {
        if (!flags.enabled(ModuleConfig.UI_EDITOR_FLOAT)) return
        // 推荐流单独调度这个任务，它只负责构造和挂载羽毛按钮。
        val task = resolver.findMethod("w34.t2", "run")?.takeIf {
            it.declaringClass.name == "w34.t2" &&
                Runnable::class.java.isAssignableFrom(it.declaringClass) &&
                it.declaringClass.declaredFields.any { field ->
                    field.type.name == "com.dragon.read.component.biz.impl.bookmall.holder.staggeredinfinite.StaggeredPagerInfiniteHolder"
                }
        }
        hooks.install("purify-editor-bookmall", task, deoptimize = true, requireVoid = true) { null }

        // 两种「我的」布局均创建已隐藏的视图，然后调用 show()，保留创建和清理流程。
        val helper = "com.dragon.read.social.pagehelper.editor.CommunityInfiniteEditorHelper"
        val show = resolver.findMethod(helper, "show")?.takeIf { it.declaringClass.name == helper }
        hooks.install("purify-editor-mine", show, deoptimize = true, requireVoid = true) { null }

        // 搜索组件没有入口时，宿主工厂本身就返回 null。
        val editor = resolver.findClass("com.dragon.read.component.biz.impl.bookmall.widge.b1")
        val factory = resolver.findMethod("em5.c", "v")?.takeIf {
            it.declaringClass == editor?.superclass && it.returnType.name == "em5.n" &&
                !java.lang.reflect.Modifier.isStatic(it.modifiers)
        }
        hooks.install("purify-editor-float", factory, deoptimize = true) { chain ->
            if (editor?.isInstance(chain.thisObject) == true) {
                log.info("hidden floating editor entrance")
                null
            } else {
                chain.proceed()
            }
        }
    }

    /**
     * 7.4.9.32 短剧新用户兴趣偏好状态门控：与 PopProxy 的 `new_user_preference_dialog` 拦截配合，
     * 避免被拦截后反复重试调度，同时覆盖信息流卡片形态（showType == 2），不影响手动修改偏好。
     */
    fun installSeriesPreferenceFilter() {
        if (!flags.enabled(ModuleConfig.POP_SERIES_PREFERENCE)) return
        val controller = resolver.findClass("zd5.j")
        val hasModelField = runCatching {
            controller?.getDeclaredField("b")?.let { field ->
                java.lang.reflect.Modifier.isStatic(field.modifiers) &&
                    field.type.name == "com.dragon.read.component.shortvideo.impl.userpreference.UserPreferenceModel"
            } == true
        }.getOrDefault(false)
        val hasShown = if (controller != null && hasModelField) {
            PurifyTargets.instanceMethod(controller, "b", java.lang.Boolean.TYPE)
        } else null
        hooks.replaceBooleanTrue("purify-series-preference-shown", hasShown, deoptimize = true)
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
            // 「会员」Tab 属于 VIP 推广入口，跟随 VIP 推广净化开关。
            if (flags.enabled(ModuleConfig.VIP_HIDE_ENTRANCE)) add("Member")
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
    // 4b. 全局「登录赚钱」金币悬浮球（GoldCoinBox）拦截
    //
    // 7.4.9.32：所有附着路径（tryAttach / handleActivityOnResumed / Tab 切换事件 / 配置变化）
    // 最终都调用 `goldcoinbox.control.a1.b0(Activity, String)`；`BsGoldBoxServiceImpl#
    // checkGoldBoxShow()` 返回 null 才允许展示，返回原因字符串即不展示。
    // ─────────────────────────────────────────────────────────────────────────

    private fun installGoldCoinPendantPurify() {
        if (!flags.enabled(ModuleConfig.UI_GOLD_COIN_PENDANT)) return

        hooks.install(
            id = "purify-gold-coin-box-attach",
            requireVoid = true,
            method = resolver.findMethod(
                "com.dragon.read.goldcoinbox.control.a1", "b0",
                "android.app.Activity", "String"
            ),
            deoptimize = true,
            body = { /* no-op */ },
        )

        val goldBoxImpl = "com.dragon.read.component.biz.impl.BsGoldBoxServiceImpl"
        for (name in listOf("checkGoldBoxShow", "checkGoldBoxShowInVideoDetail")) {
            hooks.install(
                id = "purify-gold-coin-box-show-$name",
                method = resolver.findMethod(goldBoxImpl, name)?.takeIf { it.returnType == String::class.java },
                deoptimize = true,
                body = { "FanqiePure" },
            )
        }
        hooks.replaceBooleanFalse(
            id = "purify-gold-coin-box-main-pendant",
            method = resolver.findMethod(goldBoxImpl, "enableMainPendant"),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-gold-coin-box-video-pendant",
            method = resolver.findMethod(goldBoxImpl, "enableVideoPendant"),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "purify-gold-coin-box-bookshelf-dialog",
            method = resolver.findMethod(goldBoxImpl, "isNotLoginShowGoldCoinDialogInBookShelf"),
            deoptimize = true,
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

        if (purifyMine) {
            installMinePolarisBarPurify()
            installMineCardPurify()
        }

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

    /**
     * 「我的」页福利任务条（PolarisBar）与「提现」入口由 `nr4.j#e(qr6.b)` 的返回值决定：
     * true 才显示（7.4.9.32 实现类为 `pr6.a`，类名随版本变化，故按接口动态查找）。
     */
    private fun installMinePolarisBarPurify() {
        val renderers = resolver.findClassImplementingInterface("nr4.j", methodName = "e")
        if (renderers.isEmpty()) {
            hooks.reportLoss("purify-mine-polaris-bar", "nr4.j implementation not found")
            return
        }
        val param = resolver.findClass("qr6.b")
        val target = param?.let {
            renderers.mapNotNull { cls ->
                PurifyTargets.instanceMethod(cls, "e", java.lang.Boolean.TYPE, param)
            }.singleOrNull()
        }
        hooks.replaceBooleanFalse("purify-mine-polaris-bar", target, deoptimize = true)
    }

    /**
     * 「我的」页卡片与快捷入口净化：
     *  - `ai4.c#g(q04.d)` 按 CardType 创建卡片；未注册工厂时原生即返回 null，这里对推广类
     *    卡片直接返回 null，走同一条原生路径。
     *  - `ai4.h#a(...)` 把 QUICK_ACCESS 卡片转换成入口列表；按入口标题过滤游戏中心 / 钱包等。
     */
    private fun installMineCardPurify() {
        installMinePromoCards()
        installMineQuickAccess()
    }

    private fun installMinePromoCards() {
        val cardType = resolver.findClass("com.dragon.read.component.biz.api.model.CardType")
        val cardTypeField = cardType?.takeIf { it.isEnum }?.let {
            PurifyTargets.instanceField(resolver.findClass("q04.d"), "a", it)
        }
        if (cardTypeField == null) {
            hooks.reportLoss("purify-mine-promo-cards", "missing q04.d.a: CardType")
            return
        }

        hooks.install(
            id = "purify-mine-promo-cards",
            method = resolver.findMethod("ai4.c", "g", "q04.d")?.takeIf { it.returnType.name == "ai4.i" },
            deoptimize = true,
            body = { chain ->
                val card = chain.args.firstOrNull()
                val typeName = runCatching { (cardTypeField.get(card) as? Enum<*>)?.name }.getOrNull()
                if (typeName != null && typeName in BLOCKED_MINE_CARD_TYPES) {
                    log.info("hidden mine card: $typeName")
                    null
                } else {
                    chain.proceed()
                }
            }
        )
    }

    private fun installMineQuickAccess() {
        val itemBase = resolver.findClass("ki4.m")
        val titleField = PurifyTargets.instanceField(itemBase, "a", CharSequence::class.java)
        if (itemBase == null || titleField == null) {
            hooks.reportLoss("purify-mine-quick-access", "ki4.m title field not found")
            return
        }
        hooks.install(
            id = "purify-mine-quick-access",
            method = resolver.findMethod(
                "ai4.h", "a",
                "q04.d", "androidx.fragment.app.FragmentActivity", "w97.c", "kotlin.jvm.functions.Function1"
            )?.takeIf { it.returnType == List::class.java },
            deoptimize = true,
            body = { chain ->
                val res = chain.proceed()
                val items = res as? List<*> ?: return@install res
                val kept = items.filter { item ->
                    if (item == null || !itemBase.isInstance(item)) return@filter true
                    val title = runCatching { titleField.get(item) as? CharSequence }.getOrNull()?.toString()
                    title.isNullOrBlank() || title !in BLOCKED_MINE_QUICK_ACCESS
                }
                if (kept.size == items.size) res else java.util.ArrayList(kept)
            }
        )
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
        installSearchRobotCard()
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

    // 7.4.9.32 的搜索中间页还能通过独立卡片显示 AI 横幅，三个入口配置不覆盖它。
    private fun installSearchRobotCard() {
        val id = "purify-search-ai-robot-card"
        val owner = "com.dragon.read.component.biz.impl.holder.SearchBookRobotEntranceHolder"
        val holder = resolver.findClass("androidx.recyclerview.widget.RecyclerView\$ViewHolder")
        val item = PurifyTargets.instanceField(holder, "itemView", View::class.java)
        val bind = resolver.findMethod(owner, "l4", "${owner}\$SearchBookRobotEntranceModel", "int")
        if (holder == null || item == null || bind == null || !holder.isAssignableFrom(bind.declaringClass)) {
            hooks.reportLoss(id, "search AI card binding unavailable")
            return
        }
        hooks.install(id, bind, deoptimize = true, requireVoid = true) { chain ->
            val result = chain.proceed()
            val row = item.get(chain.thisObject) as? View ?: return@install result
            // 此 ViewHolder 只绑定 AI 入口。保留正常绑定和回收流程，收起该行及其留白。
            row.visibility = View.GONE
            row.layoutParams?.let { params ->
                params.height = 0
                if (params is ViewGroup.MarginLayoutParams) {
                    params.topMargin = 0
                    params.bottomMargin = 0
                }
                row.layoutParams = params
            }
            result
        }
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

    // ─────────────────────────────────────────────────────────────────────────
    // 8. 读完后的整页推荐（「全书完」页 + 章节末推荐页）
    //
    // 7.4.9.32：
    //  - x0、wz6.d、ix6.a 在判断是否插入书末页之前先调用 e28.d.a() 推进处理链。
    //    从工厂返回的列表中过滤推荐项，不短路任何处理器的 a(e28.d)。
    //  - `reader.depend.interceptors.d / e / f` 的 `b(d28.b)` / `c(d28.b)` 负责插入章节末推荐页，
    //    返回 false 表示未插入。
    // ─────────────────────────────────────────────────────────────────────────

    private fun installReaderEndPagePurify() {
        if (!flags.enabled(ModuleConfig.UI_READER_NON_READING)) return

        val processor = resolver.findClass("e28.b")
        val step = resolver.findClass("e28.d")
        val excluded = listOf("com.dragon.read.reader.bookend.x0", "wz6.d", "ix6.a").mapNotNull { name ->
            val cls = resolver.findClass(name)
            if (cls == null || processor == null || step == null || !processor.isAssignableFrom(cls) ||
                PurifyTargets.instanceMethod(cls, "a", java.lang.Void.TYPE, step) == null
            ) {
                hooks.reportLoss("purify-reader-book-end-page:$name", "unexpected processor signature")
                null
            } else cls
        }.toSet()
        if (excluded.isNotEmpty()) {
            filterReaderList(
                "purify-reader-book-end-page",
                resolver.findMethod("fx6.q0", "a", "com.dragon.reader.lib.ReaderClient"),
                excluded,
            )
        }

        // 合并布局下，宿主另外把 BookEndLineProvider 加入章末卡片列表。
        // 保留章末排版处理器及其余卡片，仅移除生成书末双列推荐的 provider。
        val provider = resolver.findClass("xw6.c")
        val makeLine = resolver.findMethod("xw6.c", "h", "xw6.v")
        val model = resolver.findClass("com.dragon.read.reader.bookend.j2")
        if (provider == null || model == null || makeLine?.returnType?.name != "xw6.w" ||
            PurifyTargets.instanceField(provider, "a", model) == null
        ) {
            hooks.reportLoss("purify-reader-book-end-line", "unexpected BookEndLineProvider signature")
        } else {
            for (owner in listOf("xw6.l", "xw6.x")) {
                filterReaderList(
                    "purify-reader-book-end-line:$owner",
                    resolver.findMethod(owner, "b", "com.dragon.read.component.biz.interfaces.NsReaderActivity", "String"),
                    setOf(provider),
                )
            }
        }

        val interceptorBase = "com.dragon.read.reader.depend.interceptors."
        for (name in listOf("d", "e", "f")) {
            for (method in listOf("b", "c")) {
                hooks.replaceBooleanFalse(
                    id = "purify-reader-chapter-end-rec-$name$method",
                    method = resolver.findMethod(interceptorBase + name, method, "d28.b"),
                    deoptimize = true,
                )
            }
        }
    }

    private fun filterReaderList(id: String, factory: Method?, excluded: Set<Class<*>>) {
        hooks.install(
            id = id,
            method = factory?.takeIf { it.returnType == List::class.java },
            deoptimize = true,
            body = { chain ->
                val result = chain.proceed() as? List<*> ?: return@install null
                val kept = PurifyTargets.withoutProcessors(result, excluded)
                if (hooks.auditEnabled() && hooks.hitCountOf(id) <= 3) {
                    log.info("$id removed=${result.size - kept.size} total=${result.size}")
                }
                kept
            },
        )
    }

    private companion object {
        /** 始终保留核心阅读导航，防止用户误关导致主界面无法操作。 */
        val PROTECTED_TABS = setOf("BookStore", "BookShelf", "MyProfile", "Novel")

        /** 「我的」页不展示的推广类卡片（CardType 枚举名，未混淆）。 */
        val BLOCKED_MINE_CARD_TYPES = setOf(
            "POLARIS",            // 金币 / 余额 / 提现任务卡
            "EC_MAIL", "EC_COUPON", "EC_BOOK",  // 电商商城
            "DOUYIN_WALLET", "DOUYIN_MONTHLY_PAY",
            "MINI_GAME", "MINI_PROGRAM", "ACTIVITY_CENTER",
        )

        /** 「我的」页快捷入口按标题过滤（入口类名随版本混淆，标题稳定）。 */
        val BLOCKED_MINE_QUICK_ACCESS = setOf("游戏中心", "我的钱包", "钱包", "商城", "番茄商城", "提现")
    }
}
