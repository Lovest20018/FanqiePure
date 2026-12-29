package io.github.lovest20018.fanqiehook.hooks

import android.view.View
import android.view.ViewGroup
import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import io.github.lovest20018.fanqiehook.ModuleLog
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * 番茄小说非阅读区深度净化 hooks（均受 [ModuleConfig] 设置页开关控制）。
 *
 * [installAll] 内均为跨版本通用定位（无版本锁、不硬编码易漂移混淆名）：
 *  1. 底部导航栏精简（基于 `BottomTabBarLayout` + `BottomTabBarItemType` 枚举）
 *  2. 版本更新弹窗与强制更新检查拦截（`UpdateManager`）
 *  3. 书架顶部广告/活动 Banner 与下方推荐瀑布流关闭
 *  4. 书城悬浮挂件 / 小游戏激励浮球 / Lynx 挂件拦截
 *  5. 全局「登录赚钱」金币悬浮球拦截（`BsGoldBoxServiceImpl` + `"tryAttach, activity = "` 动态定位）
 *  6. 「我的」页推广板块（`SsConfig` + `MineTabPolarisBarServiceImpl` + `"FunctionItemConverter"` 动态定位）
 *  7. 搜索页 AI 入口、AI 横幅卡（签名定位）与 VIP 推广卡片净化
 *  8. 阅读器内金币进度条隐藏、短剧偏好底层状态门控、书城与「我的」页橙色羽毛发布入口隐藏
 *
 * [installVersioned] 仅收纳强依赖混淆类/方法名的特版入口（书末/章末推荐页、搜索页羽毛按钮）。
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
        installSeriesPreferenceFilter()
        installEditorFloatUniversal()
    }

    /** 仅在已核对的特版（如 7.4.9.32 / 7.5.1.32）上安装强混淆依赖的净化规则。 */
    fun installVersioned(profile: HostVersionProfile) {
        installVersionedSearchEditorFloat(profile)
        installVersionedReaderEndPagePurify(profile)
    }

    /** 书城与「我的」页的橙色羽毛发布按钮均存在未混淆稳定入口，跨版本通用。 */
    private fun installEditorFloatUniversal() {
        if (!flags.enabled(ModuleConfig.UI_EDITOR_FLOAT)) return

        // 书城推荐流调度羽毛按钮前会检查 BsBookMallEditorService.disableBookMallEditor()；
        // 返回 true 即走宿主原生禁用分支，不影响「我的」页创作中心。
        hooks.replaceBooleanTrue(
            id = "purify-editor-bookmall",
            method = resolver.findMethod(
                "com.dragon.read.component.biz.impl.BsBookMallEditorFanqieServiceIMPL",
                "disableBookMallEditor"
            ),
            deoptimize = true,
        )

        // 两种「我的」布局均创建已隐藏的视图，然后调用 show()，保留创建和清理流程。
        val helper = "com.dragon.read.social.pagehelper.editor.CommunityInfiniteEditorHelper"
        val show = resolver.findMethod(helper, "show")?.takeIf { it.declaringClass.name == helper }
        hooks.install("purify-editor-mine", show, deoptimize = true, requireVoid = true) { null }
    }

    /** 搜索组件没有入口时，宿主工厂本身就返回 null（仅限已核对的特版）。 */
    private fun installVersionedSearchEditorFloat(profile: HostVersionProfile) {
        if (!flags.enabled(ModuleConfig.UI_EDITOR_FLOAT)) return
        val editor = resolver.findClass(profile.searchEditorWidget)
        val factory = resolver.findMethod(profile.searchEditorFactoryOwner, profile.searchEditorFactoryMethod)?.takeIf {
            it.declaringClass == editor?.superclass &&
                it.returnType.name == profile.searchEditorFactoryReturn &&
                !Modifier.isStatic(it.modifiers)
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
     * 短剧新用户兴趣偏好状态门控（通用）：按稳定缓存键 `"key_has_shown_new_user_preference"`
     * 动态定位 `hasShown()Z`（7.4.9.32: `zd5.j#b`，7.5.1.32: `cf5.j#b`），
     * 与 PopProxy 的 `new_user_preference_dialog` 拦截配合，同时覆盖信息流卡片形态，不影响手动修改偏好。
     */
    private fun installSeriesPreferenceFilter() {
        if (!flags.enabled(ModuleConfig.POP_SERIES_PREFERENCE)) return
        val hasShown = resolver.findUniqueMethodByString(
            usingString = "key_has_shown_new_user_preference",
            returnTypeName = "boolean",
            paramCount = 0,
            isStatic = false,
        )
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

        var addTabMethod: Method? = null
        var getTypeMethod: Method? = null
        for (m in layoutCls.declaredMethods) {
            if (m.isSynthetic || m.parameterCount != 1 || m.returnType != java.lang.Void.TYPE) continue
            val paramCls = m.parameterTypes[0]
            val hasGetView = runCatching {
                paramCls.methods.any {
                    it.name == "getView" && it.parameterCount == 0 && View::class.java.isAssignableFrom(it.returnType)
                }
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
    // 4b. 全局「登录赚钱」金币悬浮球（GoldCoinBox）拦截（通用）
    //
    // 按日志串 `"tryAttach, activity = "` 动态定位附着入口（7.4.9.32: `a1#b0(Activity, String)`，
    // 7.5.1.32: `GoldCoinBoxManager#x0(Activity, String, boolean)`），并配合未混淆的
    // `BsGoldBoxServiceImpl` 五个闸门。
    // ─────────────────────────────────────────────────────────────────────────

    private fun installGoldCoinPendantPurify() {
        if (!flags.enabled(ModuleConfig.UI_GOLD_COIN_PENDANT)) return

        hooks.install(
            id = "purify-gold-coin-box-attach",
            requireVoid = true,
            method = resolver.findUniqueMethodByString(
                usingString = "tryAttach, activity = ",
                returnTypeName = "void",
                classNamePrefix = "com.dragon.read.goldcoinbox.",
                isStatic = false,
            )?.takeIf {
                val params = it.parameterTypes
                params.size in 2..3 && params[0].name == "android.app.Activity" &&
                    params[1] == String::class.java && (params.size == 2 || params[2] == java.lang.Boolean.TYPE)
            },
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
    // 5. 「我的」页 & 书架推荐流 & 章末送礼配置拦截（SettingsManager Impl + SsConfigMgr 兜底）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installMineAndSsConfigPurify() {
        val hideBookshelfFeed = flags.enabled(ModuleConfig.UI_BOOKSHELF_FEED)
        val purifyMine = flags.enabled(ModuleConfig.UI_MINE_PURIFY)
        val hideMineFeed = flags.enabled(ModuleConfig.UI_MINE_FEED)
        val hideReaderGift = flags.enabled(ModuleConfig.READER_GIFT)
        if (!hideBookshelfFeed && !purifyMine && !hideMineFeed && !hideReaderGift) return

        if (purifyMine) {
            installMinePolarisBarPurify()
            installMineCardPurify()
            installKmpMineCardPurify()
        }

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
        if (hideReaderGift) {
            hookConfigFieldMutation(
                id = "purify-chapter-end-gift-config",
                implClass = "com.dragon.read.base.ssconfig.template.IChapterEndGiftConfig\$\$Impl",
                fieldName = "enable",
                value = false,
            )
        }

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
                        "com.dragon.read.base.ssconfig.template.ChapterEndGiftConfig" ->
                            if (hideReaderGift) setFieldSafe(res, "enable", false)
                    }
                    res
                }
            )
        }
    }

    /**
     * 「我的」页福利任务条（PolarisBar）与「提现」入口（通用）：
     * 从未混淆的 `MineTabPolarisBarServiceImpl#getDowngradeRender()` 反射取得渲染接口
     *（7.4.9.32: `nr4.j`，7.5.1.32: `ss4.j`），再拦截其实现类上所有以同参数据对象为参数的
     * boolean 展示判断（7.4.9.32: `pr6.a#b/e`，7.5.1.32: `dt6.a#c/e`）。
     */
    private fun installMinePolarisBarPurify() {
        val serviceCls = resolver.findClass("com.dragon.read.polaris.mine.user.info.MineTabPolarisBarServiceImpl")
        val iface = runCatching {
            serviceCls?.getDeclaredMethod("getDowngradeRender")?.returnType
        }.getOrNull()
        if (iface == null || !iface.isInterface) {
            hooks.reportLoss("purify-mine-polaris-bar", "MineTabPolarisBarServiceImpl#getDowngradeRender missing")
            return
        }
        val renderers = resolver.findClassImplementingInterface(iface.name)
        if (renderers.isEmpty()) {
            hooks.reportLoss("purify-mine-polaris-bar", "${iface.name} implementation not found")
            return
        }
        val contract = runCatching { iface.declaredMethods.toList() }.getOrDefault(emptyList())
        val paramType = contract
            .filter {
                !it.isSynthetic &&
                    it.parameterCount == 1 &&
                    it.returnType != java.lang.Boolean.TYPE &&
                    it.returnType != java.lang.Void.TYPE
            }
            .map { it.parameterTypes[0] }
            .distinct()
            .singleOrNull()
        if (paramType == null) {
            hooks.reportLoss("purify-mine-polaris-bar", "cannot infer param type from ${iface.name}")
            return
        }
        val gates = contract.filter {
            it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.contentEquals(arrayOf(paramType)) &&
                !Modifier.isStatic(it.modifiers) && !it.isSynthetic
        }
        if (gates.size != 2 || renderers.size != 1) {
            hooks.reportLoss("purify-mine-polaris-bar", "unexpected renderer contract on ${iface.name}")
            return
        }
        val targets = gates.mapNotNull {
            PurifyTargets.instanceMethod(renderers.single(), it.name, java.lang.Boolean.TYPE, paramType)
        }
        if (targets.size != gates.size) {
            hooks.reportLoss("purify-mine-polaris-bar", "missing show gate on ${iface.name} impl")
            return
        }
        for (m in targets) {
            hooks.replaceBooleanFalse(
                "purify-mine-polaris-bar:${m.declaringClass.name}#${m.name}",
                m,
                deoptimize = true,
            )
        }
    }

    /**
     * 「我的」页卡片与快捷入口净化（通用）：
     *  - 先以稳定日志串 `"FunctionItemConverter"` 动态定位快捷入口转换器（7.4.9.32: `ai4.h#a`，
     *    7.5.1.32: `cj4.h#a`），其第 0 个参数即卡片数据模型（`q04.d` / `k14.d`）；
     *  - 从卡片数据模型反射取得唯一的 `CardType` 枚举字段，再在同包下按单一参数类型反查
     *    卡片工厂（`ai4.c#g` / `cj4.c#g`），对推广类卡片返回 null；
     *  - 快捷入口列表项的标题字段沿继承链动态缓存 `a: CharSequence`，不写死基类名。
     */
    private fun installMineCardPurify() {
        val quickAccess = resolver.findUniqueMethodByString(
            usingString = "FunctionItemConverter",
            returnTypeName = "java.util.List",
            paramCount = 4,
            isStatic = true,
        )?.takeIf {
            it.parameterTypes[1].name == "androidx.fragment.app.FragmentActivity" &&
                it.parameterTypes[3].name == "kotlin.jvm.functions.Function1"
        }
        if (quickAccess == null) {
            hooks.reportLoss("purify-mine-promo-cards", "FunctionItemConverter method not found")
            hooks.reportLoss("purify-mine-quick-access", "FunctionItemConverter method not found")
            return
        }
        installMinePromoCards(quickAccess)
        installMineQuickAccess(quickAccess)
    }

    private fun installMinePromoCards(quickAccess: Method) {
        val cardModelCls = quickAccess.parameterTypes.firstOrNull()
        val cardType = resolver.findClass("com.dragon.read.component.biz.api.model.CardType")
        val cardTypeField = cardType?.takeIf { it.isEnum }?.let {
            PurifyTargets.uniqueInstanceFieldOfType(cardModelCls, it)
        }
        if (cardModelCls == null || cardTypeField == null) {
            hooks.reportLoss("purify-mine-promo-cards", "missing CardType field on mine card model")
            return
        }
        val pkg = quickAccess.declaringClass.name.substringBeforeLast('.', "")
        val factory = if (pkg.isNotEmpty()) {
            resolver.findUniqueSingleParamMethodInPackage("$pkg.", cardModelCls.name, isStatic = false)
        } else null
        hooks.install(
            id = "purify-mine-promo-cards",
            method = factory,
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

    private fun installMineQuickAccess(quickAccess: Method) {
        val titleFields = ConcurrentHashMap<Class<*>, Field>()
        val noTitleClasses = ConcurrentHashMap.newKeySet<Class<*>>()
        hooks.install(
            id = "purify-mine-quick-access",
            method = quickAccess,
            deoptimize = true,
            body = { chain ->
                val res = chain.proceed()
                val items = res as? List<*> ?: return@install res
                val kept = items.filter { item ->
                    if (item == null) return@filter true
                    val itemCls = item.javaClass
                    if (itemCls in noTitleClasses) return@filter true
                    val field = titleFields[itemCls] ?: PurifyTargets.findInstanceField(
                        itemCls, "a", CharSequence::class.java
                    )?.also { titleFields[itemCls] = it } ?: run {
                        noTitleClasses.add(itemCls)
                        return@filter true
                    }
                    val title = runCatching { field.get(item) as? CharSequence }.getOrNull()?.toString()
                    title.isNullOrBlank() || title !in BLOCKED_MINE_QUICK_ACCESS
                }
                if (kept.size == items.size) res else java.util.ArrayList(kept)
            }
        )
    }

    // 两版 MyTabCellType 均无底部推荐流类型，推荐流由独立的 MineTabStaggeredFeed 配置控制。
    private fun installKmpMineCardPurify() {
        val id = "purify-kmp-mine-cards"
        val manager = "com.dragon.read.kmp.mine.tab.data.MineTabCardDataManager"
        val model = "com.dragon.read.rpc.model."
        val response = model + "GetMyTabPlanRespData"
        val publish = resolver.findMethodBySignature(manager, "void", response, "String")
            ?.takeIf { Modifier.isStatic(it.modifiers) }
        if (publish == null) {
            hooks.reportLoss(id, "missing KMP publish method")
            return
        }
        val filter = runCatching {
            MineCardFilter(
                publish.parameterTypes[0],
                requireNotNull(resolver.findClass(model + "MyTabCellData")),
                requireNotNull(resolver.findClass(model + "MyTabCellType")),
            )
        }.getOrElse {
            hooks.reportLoss(id, "unexpected KMP model: ${it.javaClass.simpleName}")
            return
        }
        hooks.install(id, publish, deoptimize = true, requireVoid = true) { chain ->
            val original = chain.args[0]
            val filtered = runCatching { filter.filter(original) }.getOrElse {
                log.warn("KMP mine filter skipped: ${it.javaClass.simpleName}")
                return@install chain.proceed()
            }
            if (filtered === original) return@install chain.proceed()
            if (hooks.auditEnabled()) log.info("filtered KMP mine promotions")
            chain.proceed(arrayOf(filtered, chain.args[1]))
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
    // 6. 搜索页 AI 入口 & 搜索结果 VIP 推广卡片净化（通用）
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

    // 搜索中间页独立 AI 横幅卡：参数与返回类型均未混淆，按签名定位跨版本通用（749: l4, 751: o4）。
    private fun installSearchRobotCard() {
        val id = "purify-search-ai-robot-card"
        val owner = "com.dragon.read.component.biz.impl.holder.SearchBookRobotEntranceHolder"
        val holder = resolver.findClass("androidx.recyclerview.widget.RecyclerView\$ViewHolder")
        val item = PurifyTargets.instanceField(holder, "itemView", View::class.java)
        val bind = resolver.findMethodBySignature(
            owner, "void", "${owner}\$SearchBookRobotEntranceModel", "int"
        )
        if (holder == null || item == null || bind == null || !holder.isAssignableFrom(bind.declaringClass)) {
            hooks.reportLoss(id, "search AI card binding unavailable")
            return
        }
        hooks.install(id, bind, deoptimize = true, requireVoid = true) { chain ->
            val result = chain.proceed()
            val row = item.get(chain.thisObject) as? View ?: return@install result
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
    // 7. 阅读器内非阅读金币进度浮条隐藏（通用）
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
    // 8. 读完后的整页推荐（「全书完」页 + 章节末推荐页，仅限特版适配表）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installVersionedReaderEndPagePurify(profile: HostVersionProfile) {
        if (!flags.enabled(ModuleConfig.UI_READER_NON_READING)) return

        val processor = resolver.findClass(profile.bookEndProcessorIface)
        val step = resolver.findClass(profile.bookEndProcessorStep)
        val excluded = profile.bookEndExcludedProcessors.mapNotNull { name ->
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
                resolver.findMethod(
                    profile.bookEndProcessorFactoryOwner,
                    profile.bookEndProcessorFactoryMethod,
                    "com.dragon.reader.lib.ReaderClient"
                ),
                excluded,
            )
        }

        val provider = resolver.findClass(profile.bookEndLineProvider)
        val makeLine = resolver.findMethod(
            profile.bookEndLineProvider, profile.bookEndLineMethod, profile.bookEndLineParam
        )
        val model = resolver.findClass("com.dragon.read.reader.bookend.j2")
        if (provider == null || model == null || makeLine?.returnType?.name != profile.bookEndLineReturn ||
            PurifyTargets.instanceField(provider, "a", model) == null
        ) {
            hooks.reportLoss("purify-reader-book-end-line", "unexpected BookEndLineProvider signature")
        } else {
            for (owner in profile.bookEndLineOwners) {
                filterReaderList(
                    "purify-reader-book-end-line:$owner",
                    resolver.findMethod(
                        owner, "b", "com.dragon.read.component.biz.interfaces.NsReaderActivity", "String"
                    ),
                    setOf(provider),
                )
            }
        }

        val interceptorBase = "com.dragon.read.reader.depend.interceptors."
        for (name in listOf("d", "e", "f")) {
            for (method in listOf("b", "c")) {
                hooks.replaceBooleanFalse(
                    id = "purify-reader-chapter-end-rec-$name$method",
                    method = resolver.findMethod(interceptorBase + name, method, profile.chapterEndInterceptorParam),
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
