package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import io.github.lovest20018.fanqiehook.ModuleLog
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

class AdHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val log: ModuleLog,
    private val flags: Flags,
) {

    /** Per implementation/position hit counters used to keep the hot-path logs bounded. */
    private val positionLogCounts = ConcurrentHashMap<String, Int>()

    fun installAll() {
        val splashOn = flags.enabled(ModuleConfig.AD_SPLASH_TOPVIEW)
        val bookmallOn = flags.enabled(ModuleConfig.AD_BOOKMALL_SCREEN)
        val readerOn = flags.enabled(ModuleConfig.AD_READER)
        val audioComicOn = flags.enabled(ModuleConfig.AD_AUDIO_COMIC)
        val seriesOn = flags.enabled(ModuleConfig.AD_SHORT_SERIES)

        if (readerOn) {
            installReaderHooks()
            installReaderAdManagerHooks()
            installInspireAdHooks()
        }
        if (splashOn) {
            installTopViewHooks()
            installSplashAdHooks()
            installExperimentalSplashHook()
            installFullScreenDependGate()
        }
        if (bookmallOn) {
            installActivityScreenAdManagers()
        }
        if (seriesOn) {
            installSeriesPauseHooks()
            installShortSeriesAdHooks()
        }
        if (audioComicOn) {
            installAudioAdHooks()
        }
        if (splashOn || bookmallOn || readerOn || audioComicOn || seriesOn || flags.enabled(ModuleConfig.AD_BLOCK_REWARD_ALL)) {
            installPositionFilter()
        }
        if (flags.enabled(ModuleConfig.VIP_HIDE_ENTRANCE)) {
            installVipEntranceHooks()
        }
        if (flags.enabled(ModuleConfig.UI_READER_NON_READING)) {
            installReaderShortSeriesBannerHook()
            installSeriesGuideHook()
        }

        installExtendedAdHooks(
            splashOn = splashOn,
            bookmallOn = bookmallOn,
            readerOn = readerOn,
            audioComicOn = audioComicOn,
            seriesOn = seriesOn,
        )
        installPopupAdInterceptor()
    }


    // ─────────────────────────────────────────────────────────────────────────
    // 12. 全屏广告 / 开屏的「根闸」
    //
    //   实测结论：番茄的开屏与全屏福利广告**不经过** NsAdImpl 的开屏位置与
    //   OpeningScreenADActivity（那是红果的 Activity 路径），而是由一个专门的管理器决策：
    //
    //     - 依赖层闸门：`NsUtilsDependImpl.canShowScreenAd(Object)Z`
    //       由接口 `com.dragon.read.NsUtilsDepend` 声明；全库（287353 个类）只有这一个实现，
    //       即它是一个干净的公共判定点。
    //     - 管理器：接口 `com.dragon.read.ad.screen.IActivityScreenAdManager`
    //       （“全屏福利广告管理器”），其实现类上的零参 boolean 方法即展示判定。
    //       73732 上实现类唯一（`ua3.f`），两个判定方法是 `a()Z` 与 `onScreenAdDialogShow()Z`。
    //
    //   为什么按「接口反查 + 零参 boolean」而不是写死名字：类名和方法名都是混淆的，且
    //   73732 相对更早版本已经改过名（旧版实现类是别的混淆名、判定方法叫 b/c），写死必然失效。
    //
    //   证据来源：同类模块目标表交叉核对 + 本机 73732 DEX 核验（接口实现类唯一、
    //   boolean 方法签名一一对应、两次调用点计数一致）。
    // ─────────────────────────────────────────────────────────────────────────

    private fun installFullScreenDependGate() {
        hooks.install(
            id = "fullscreen-ad-depend-gate",
            method = resolver.findMethod(
                "com.dragon.read.component.NsUtilsDependImpl",
                "canShowScreenAd",
                "Object"
            ),
            deoptimize = true,
            body = {
                log.info("blocked fullscreen-ad gate: NsUtilsDependImpl.canShowScreenAd")
                false
            },
        )
    }

    private fun installActivityScreenAdManagers() {
        val iface = "com.dragon.read.ad.screen.IActivityScreenAdManager"
        val impls = resolver.findClassImplementingInterface(iface, "onScreenAdDialogShow")
        if (impls.isEmpty()) {
            log.warn("fullscreen-ad: DexKit found no $iface impl; only the depend gate is hooked")
            hooks.reportLoss("fullscreen-ad", "no IActivityScreenAdManager impl on this host")
            return
        }
        for (cls in impls) {
            val gates = runCatching {
                cls.declaredMethods.filter {
                    it.parameterCount == 0 &&
                        it.returnType == java.lang.Boolean.TYPE &&
                        !java.lang.reflect.Modifier.isStatic(it.modifiers)
                }
            }.getOrElse { t ->
                log.warn("fullscreen-ad: cannot enumerate ${cls.name} methods (${t.javaClass.simpleName})")
                emptyList()
            }
            if (gates.isEmpty()) {
                log.warn("fullscreen-ad: no zero-arg boolean gate found on ${cls.name}")
                hooks.reportLoss("fullscreen-ad", "no zero-arg boolean gate on ${cls.name}")
            }
            for (m in gates) {
                hooks.replaceBooleanFalse(
                    id = "fullscreen-ad:${cls.name}#${m.name}",
                    method = m,
                    deoptimize = true,
                )
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. Reader hooks
    //   NsAdImpl.needReadFlowAdLine(ReaderClient)Z
    //   NsAdImpl.canReaderVideoAdShow()Z
    //   ReaderAdManager.canLoadAd(String)Z
    // ─────────────────────────────────────────────────────────────────────────

    private fun installReaderHooks() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"

        hooks.replaceBooleanFalse(
            id = "read-flow-ad-line",
            method = resolver.findMethod(
                nsAd,
                "needReadFlowAdLine",
                "com.dragon.reader.lib.ReaderClient"
            ),
            deoptimize = true,
        )

        hooks.replaceBooleanFalse(
            id = "reader-video-ad",
            deoptimize = true,
            method = resolver.findMethod(nsAd, "canReaderVideoAdShow"),
        )

        hooks.replaceBooleanFalse(
            id = "reader-ad-for-sati",
            method = resolver.findMethod(
                "com.dragon.read.reader.ad.ReaderAdManager",
                "canLoadAd",
                "String"
            ),
            deoptimize = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. TopView hooks
    //   NsAdImpl.checkCanShowTopViewInMainPage(AbsActivity)Z
    //   NsAdImpl.checkCanShowTopViewInReader(AbsActivity, ReaderClient, String)Z
    // ─────────────────────────────────────────────────────────────────────────

    private fun installTopViewHooks() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"

        hooks.replaceBooleanFalse(
            id = "topview-main",
            deoptimize = true,
            method = resolver.findMethod(
                nsAd,
                "checkCanShowTopViewInMainPage",
                "com.dragon.read.base.AbsActivity"
            ),
        )

        hooks.replaceBooleanFalse(
            id = "topview-reader",
            deoptimize = true,
            method = resolver.findMethod(
                nsAd,
                "checkCanShowTopViewInReader",
                "com.dragon.read.base.AbsActivity",
                "com.dragon.reader.lib.ReaderClient",
                "String"
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. Short-series pause-ad hooks
    //   SeriesPauseAdImpl.enablePauseAd()Z
    //   SeriesPauseAdImpl.canShowPauseAd(ti4.h)Z
    //
    //   `canShowPauseAd` takes an obfuscated interface (ti4.h / so4.h / vq4.i depending on
    //   version and host) as its single argument. The interface name changes between Fanqie
    //   releases, so we resolve by name + return type via [ClassResolver.findMethodIgnoringParams]
    //   to remain version-resilient.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installSeriesPauseHooks() {
        val pause = "com.dragon.read.ad.onestop.seriespause.impl.SeriesPauseAdImpl"

        hooks.replaceBooleanFalse(
            id = "series-pause-enable",
            deoptimize = true,
            method = resolver.findMethod(pause, "enablePauseAd"),
        )

        hooks.replaceBooleanFalse(
            id = "series-pause-show",
            deoptimize = true,
            method = resolver.findMethodIgnoringParams(pause, "canShowPauseAd", returnTypeName = "boolean"),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. Position filter (the "surgical" hook — most defensive)
    //
    //   NsAdImpl.checkAdAvailable(String position, String source)Z
    //   <NsAdConfigManagerApi impl>.checkAdAvailable(String, String)Z              (impl = h83.a in 73532)
    //
    //   Multiple call sites are hit. The second implementation lives on a class that implements
    //   `com.dragon.read.ad.manager.NsAdConfigManagerApi` and serves as the ad-config cache
    //   front-end. The implementation class is obfuscated (`fe3.a` in 73532, `lf3.a` in Fanqie
    //   73732, `yb3.a` in Hongguo 73732 — it is renamed every release), so we resolve it through
    //   DexKit by interface name.
    //   Hooking both gives defence-in-depth; the DexKit lookup degrades to a no-op if the bridge
    //   fails to initialise (logged WARN) or no impl class can be located.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installPositionFilter() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"
        installPositionFilterOn(nsAd)

        val impls = resolver.findClassImplementingInterface(
            interfaceName = "com.dragon.read.ad.manager.NsAdConfigManagerApi",
            methodName = "checkAdAvailable"
        )
        if (impls.isEmpty()) {
            log.warn("position-filter: DexKit found no NsAdConfigManagerApi impl; only NsAdImpl hooked")
            hooks.reportLoss("position-filter", "no NsAdConfigManagerApi impl on this host")
        } else {
            for (cls in impls) {
                if (cls.name == nsAd) continue
                installPositionFilterOn(cls.name)
            }
        }
    }

    private fun installPositionFilterOn(className: String) {
        val method = resolver.findMethod(className, "checkAdAvailable", "String", "String")
        hooks.installBooleanFilter(
            id = "position-filter:$className",
            method = method,
            // 必须 deoptimize —— 这条是**唯一**一条曾经漏掉的。
            //
            // 静态复核（73932，DexSQL 全量调用图）确认 `checkAdAvailable` 是主进程里所有广告位
            // 可用性的**唯一汇聚点**：AB 表方法 `b(String)` 只被它调用，不带 source 的包装
            // `c(String)`（日志名 checkAdAvailableWithoutSource）也只是
            // `checkAdAvailable(position, null)`，其余 44 个调用点全部直接打在这里。
            // 也就是说：只要这条 hook 生效，任何位置都拿不到广告；反过来说，**只要有一个调用点
            // 没被 hook 住，它就会原样拿到真实判定结果**。
            //
            // 而 ART 会把这种被高频调用的小方法内联进调用方，内联出去的副本不经过 hook ——
            // 表现正是用户报的那种「大部分时候拦住了、偶尔漏一条，日志里连一行记录都没有」。
            // 其余闸门（阅读器、TopView、开屏、听书）一直是 deoptimize = true，只有这条当初
            // 写成了 false，所以漏拦只可能出在它身上。
            deoptimize = true,
            shouldBlock = { args ->
                val position = (args.getOrNull(0) as? String).orEmpty()
                val blockRewardAll = flags.enabled(ModuleConfig.AD_BLOCK_REWARD_ALL)
                val reward = !blockRewardAll && position in PRESERVED_POSITIONS
                val hit = positionLogCounts.merge("$className|$position", 1, Int::plus) ?: 1
                val shouldLog = hit <= POSITION_LOG_FIRST || hit % POSITION_LOG_EVERY == 0

                if (reward) {
                    if (shouldLog) {
                        log.info(
                            "allow reward ad position=$position source=${args.getOrNull(1)} " +
                                "via $className.checkAdAvailable (hit=$hit)"
                        )
                    }
                    false
                } else {
                    if (shouldLog) {
                        val kind = when {
                            position in PRESERVED_POSITIONS -> "reward-blocked"
                            position in BLOCKED_POSITIONS -> "passive"
                            else -> "unnamed"
                        }
                        log.info(
                            "blocked ad position=$position source=${args.getOrNull(1)} " +
                                "kind=$kind via $className.checkAdAvailable (hit=$hit)"
                        )
                    }
                    true
                }
            }
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. VIP entrance hooks
    //   NsVipImpl.canShowVipEntranceHere(VipEntrance)Z
    //   NsVipImpl.canShowVipEntranceInAd()Z
    //
    //   Cosmetic only: hides VIP upsell entry points; does NOT touch entitlement data, VipInfoModel,
    //   or any server-validated VIP flag.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installVipEntranceHooks() {
        val nsVip = "com.dragon.read.component.biz.impl.NsVipImpl"

        hooks.replaceBooleanFalse(
            id = "hide-vip-entrance",
            deoptimize = true,
            method = resolver.findMethod(
                nsVip,
                "canShowVipEntranceHere",
                "com.dragon.read.component.biz.api.data.VipEntrance"
            ),
        )

        hooks.replaceBooleanFalse(
            id = "hide-vip-entrance-in-ad",
            deoptimize = true,
            method = resolver.findMethod(nsVip, "canShowVipEntranceInAd"),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. ReaderAdManager extended hooks
    //   needInterceptFetchAd(String)Z
    //
    //   When `canLoadAd` already returns false, `needInterceptFetchAd` is the second line of defence
    //   that decides whether to actually issue the network request. Hooking it is safer than hooking
    //   the request layer because we still let non-passive code paths fall through.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installReaderAdManagerHooks() {
        hooks.replaceBooleanTrue(
            id = "reader-fetch-intercept",
            deoptimize = true,
            method = resolver.findMethod(
                "com.dragon.read.reader.ad.ReaderAdManager",
                "needInterceptFetchAd",
                "String"
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 7. Inspire / reward hooks
    //
    //   These methods live on NsAdImpl and control whether an "inspire"-style ad surfaces.
    //   We DO NOT blanket-disable them (reward/coin flows rely on them); we only force the
    //   passive "isXxxAvailable" flags to false so the entry-point UI hides the slot.
    //
    //   If a method name turns out not to exist on NsAdImpl in a future version, [resolver.findMethod]
    //   returns null and [HookManager.replaceBooleanFalse] logs a WARN. No silent skip.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installInspireAdHooks() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"

        // Hide the "no-ad gift" UI banner. Does NOT disable user-initiated rewards.
        hooks.replaceBooleanTrue(
            id = "inspire-disable-ad-gift",
            deoptimize = true,
            method = resolver.findMethod(nsAd, "disableAdGift"),
        )

        // Disable banner dismiss animation, which is purely cosmetic and tightly bound to ad UX.
        hooks.replaceBooleanTrue(
            id = "inspire-disable-banner-dismiss-anim",
            deoptimize = true,
            method = resolver.findMethod(nsAd, "disableBannerDismissAnimation"),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 8. Experimental splash attribution hook
    //
    //   AttributionManager.hasHitAttribution()Z
    //
    //   Defaults to OFF. Splash attribution is the channel by which the splash ad tracks
    //   installation source. Returning false skips it, but the splash ad may still show.
    //   Enable only if you understand the compliance implication.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installExperimentalSplashHook() {
        if (!ENABLE_ATTRIBUTION_SPLASH_BYPASS) return
        hooks.replaceBooleanFalse(
            id = "experimental-splash-attribution",
            deoptimize = true,
            method = resolver.findMethod(
                "com.dragon.read.pages.splash.AttributionManager",
                "hasHitAttribution"
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 9. Audio-book ad hooks (听书贴片广告)
    //
    //   NsAdImpl.enableRequestAudioInfoFlowAd()Z
    //   NsAdImpl.enableRequestAudioPatchAd()Z
    //
    //   Both are thin delegates: they read `BsAudioAdService.IMPL` and call the
    //   interface method if the service is present, else return false. Call-site analysis
    //   (invoke-site counting, interface dispatch included) shows BsAudioAdService's two
    //   methods are invoked ONLY from NsAdImpl — no business code calls the service
    //   singleton directly, so hooking NsAdImpl is a complete entry-point cut.
    //
    //   These two gates decide whether 听书 audio flow and audiobook patch slots are wired
    //   up to the ad SDK. The audio module uses its own position namespace, so in addition
    //   to these two switches the positions `audio_info_flow_ad` / `audio_patch_ad` are
    //   listed in [BLOCKED_POSITIONS] as a second line of defence.
    //   Forcing both to false cuts the audio-book ad pipeline at the entry point without
    //   touching reward / coin flows. Same resilience pattern as section 7 — if either
    //   method is renamed in a future build, [resolver.findMethod] returns null and the
    //   hook is skipped with a WARN log; nothing else is affected.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installAudioAdHooks() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"

        hooks.replaceBooleanFalse(
            id = "audio-info-flow-ad",
            method = resolver.findMethod(nsAd, "enableRequestAudioInfoFlowAd"),
            deoptimize = true,
        )

        hooks.replaceBooleanFalse(
            id = "audio-patch-ad",
            method = resolver.findMethod(nsAd, "enableRequestAudioPatchAd"),
            deoptimize = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10. Short-series ad hooks (红果短剧 / com.phoenix.read 侧)
    //
    //   Targeted at the Hongguo-only ad slots on the dragon baseline (versionCode 73532).
    //   A single `AdHooks` instance covers both Fanqie (`com.dragon.read`) and Hongguo
    //   (`com.phoenix.read`): classes absent on the Fanqie side resolve to null via
    //   [ClassResolver.findMethod] and [HookManager.replaceBooleanFalse] logs a WARN.
    //
    //   Hook points (validated against the Hongguo APK):
    //     - SeriesBannerAdConfig.enableBanner()Z / enableSdkSettings()Z
    //       (implements ISeriesBannerAdConfig) — short-series banner ad master switch.
    //     - HongguoBannerServiceImpl.enableShortSeriesAdJoinRevert()Z
    //       (implements BsBannerService) — Hongguo-specific banner service.
    //     - ExperimentUtil.p()Z / q0()Z — multi-series flow ad master switch and
    //       landscape insert ad switch (read from SeriesAdConfig / ShortSeriesLandscapeInsertAdConfig).
    //       NOTE: previously hardcoded `p0()` which does NOT exist in v7.3.5.32 (fixed to `p()`).
    // ─────────────────────────────────────────────────────────────────────────

    private fun installShortSeriesAdHooks() {
        // 短剧 banner 广告
        hooks.replaceBooleanFalse(
            id = "series-banner-enable",
            method = resolver.findMethod(
                "com.dragon.read.ad.onestop.seriesbanner.config.SeriesBannerAdConfig",
                "enableBanner"
            ),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "series-banner-sdk-settings",
            deoptimize = true,
            method = resolver.findMethod(
                "com.dragon.read.ad.onestop.seriesbanner.config.SeriesBannerAdConfig",
                "enableSdkSettings"
            ),
        )
        // 短剧广告总开关 + 横屏插入广告开关
        //
        // 两个开关原本硬编码为 `ExperimentUtil#p()` / `ExperimentUtil#q0()`，但混淆名宿主
        // 每次升级都可能换——实测 73732 的 `q0()Z` 在 73917 改名 `s0()Z`，原 `q0` 现在
        // 返回 `long`，不再是这个开关。继续硬编码就要每次升级后重新对字母。
        //
        // 改用「按读取的稳定配置字段反查 getter」：字段名是业务名，跨版本不变；ClassResolver
        // 用 DexKit 跑查询，唯一命中即用，多命中/不命中都返回 null 并 WARN（绝不在这里猜）。
        // DexKit 不可用时回退按名字查——老版本仍能命中；73917 上 `q0` 解析为 long 方法，按
        // `replaceBooleanFalse` 的返回类型检查自然跳过，至少不会挂错开关。
        hooks.replaceBooleanFalse(
            id = "short-series-ad-enable",
            method = resolver.findNoArgBooleanGetterReadingField(
                "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                "enableMultiSeriesFlowAd"
            ) ?: resolver.findMethod(
                "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                "p"
            ),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "short-series-landscape-insert-ad",
            deoptimize = true,
            method = resolver.findNoArgBooleanGetterReadingField(
                "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                "landscapeInsertAdEnable"
            ) ?: resolver.findMethod(
                "com.dragon.read.reader.ad.experiment.ExperimentUtil",
                "q0"
            ),
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10a. Reader short-series / natural-flow promotion banner
    //
    //   The legacy hardcoded `v93.d#r()` drifted out of existence after 7.4.3.32 (in 7.4.9.32
    //   `v93.d` is an unrelated class). Use the stable, unobfuscated control gates verified in
    //   7.4.9.32 DEX instead:
    //     - NsAdDependImpl.enableReaderNaturalFlowBanner()Z -> false
    //     - NsAdDependImpl.isReaderNaturalFlowBannerMoveToKmp()Z -> false
    //     - ReaderNaturalFlowBannerRequestManager.requestReaderNaturalFlowBannerIfNeed(ReaderClient)V -> no-op
    //     - ReaderNaturalFlowBannerMemoryManager.hasNaturalFlowBannerMemory()Z -> false
    //     - NsAdImpl.hasNaturalFlowBannerMemory()Z -> false
    //   Reader content, the bookmall short-series tab, and direct short-series pages remain untouched.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installReaderShortSeriesBannerHook() {
        val nsAdDepend = "com.dragon.read.component.NsAdDependImpl"
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"

        hooks.replaceBooleanFalse(
            id = "reader-natural-flow-banner-enable",
            method = resolver.findMethod(nsAdDepend, "enableReaderNaturalFlowBanner"),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "reader-natural-flow-banner-kmp",
            method = resolver.findMethod(nsAdDepend, "isReaderNaturalFlowBannerMoveToKmp"),
            deoptimize = true,
            knownMissingOnMiss = true,
        )
        hooks.install(
            id = "reader-natural-flow-banner-request",
            requireVoid = true,
            method = resolver.findMethod(
                "com.dragon.read.ad.banner.manager.ReaderNaturalFlowBannerRequestManager",
                "requestReaderNaturalFlowBannerIfNeed",
                "com.dragon.reader.lib.ReaderClient"
            ),
            deoptimize = true,
            body = { /* no-op: do not request reader short-series / natural-flow promotion banners */ },
        )
        hooks.replaceBooleanFalse(
            id = "reader-natural-flow-banner-memory",
            method = resolver.findMethod(
                "com.dragon.read.ad.banner.manager.ReaderNaturalFlowBannerMemoryManager",
                "hasNaturalFlowBannerMemory"
            ),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "reader-natural-flow-banner-nsad-memory",
            method = resolver.findMethod(nsAd, "hasNaturalFlowBannerMemory"),
            deoptimize = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10b. Novel-page short-series promotion guide
    //
    //   This is not an ad-slot decision and therefore bypasses checkAdAvailable().
    //   The manager class and its interface change obfuscated names on every release
    //   (74132: a34.o / ym4.q0; 74332: e44.o / bo4.q0; 74932: y64.o / nr4.q0),
    //   so resolve directly by the stable parameter type `SeriesGuideFloatingView`
    //   via DexKit without hardcoding any obfuscated interface name.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installSeriesGuideHook() {
        val guideViewName =
            "com.dragon.read.component.biz.impl.bookmall.videotab.guide.SeriesGuideFloatingView"
        val guideView = resolver.findClass(guideViewName) ?: run {
            hooks.reportLoss("series-guide-promotion-enable", "SeriesGuideFloatingView not found")
            return
        }

        // 先按稳定参数类型 `SeriesGuideFloatingView` 反查拥有 `(SeriesGuideFloatingView)V` 方法的类，
        // 筛选出同时带静态无参 boolean 开关方法的管理器类（74132: a34.o, 74332: e44.o, 74932: y64.o）。
        val manager = resolver.findClassesWithSingleParamMethod(guideViewName, "void")
            .firstOrNull { cls ->
                cls.declaredMethods.any { m ->
                    m.parameterCount == 0 &&
                        m.returnType == java.lang.Boolean.TYPE &&
                        Modifier.isStatic(m.modifiers)
                }
            }
            ?: listOf("nr4.q0", "bo4.q0", "ym4.q0")
                .flatMap { iface ->
                    runCatching {
                        resolver.findClassImplementingInterface(iface, methodName = "onLoginFailed")
                    }.getOrDefault(emptyList())
                }
                .firstOrNull { cls ->
                    cls.declaredMethods.any { method ->
                        method.parameterCount == 1 &&
                            method.parameterTypes[0] == guideView
                    }
                }

        val statics = manager?.declaredMethods
            ?.filter { method ->
                method.parameterCount == 0 &&
                    method.returnType == java.lang.Boolean.TYPE &&
                    Modifier.isStatic(method.modifiers)
            }
            ?.map { it.apply { isAccessible = true } }
            .orEmpty()
        val enableGate = statics.firstOrNull { it.name == "f" } ?: statics.singleOrNull()

        hooks.replaceBooleanFalse(
            id = "series-guide-promotion-enable",
            method = enableGate,
            deoptimize = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 11. Splash-ad bypass (开屏广告)
    //
    //   Hongguo shows an interstitial splash ad when returning to the app (hot start)
    //   via OpeningScreenADActivity. Reverse engineering confirmed:
    //     - The flow does NOT route through the boolean switches above nor the position
    //       filter ("splash_ad" strings in SplashHelper are telemetry only).
    //     - `NsAdImpl.openOpeningScreenAdActivity(Context, PageRecorder)V` is the launch
    //       entry (dispatched from NsAppNavigator through NsAdApi).
    //     - OpeningScreenADActivity mounts the ad views via showBrandAdView /
    //       showImcSplashView / showNaturalAdView(View)V.
    //
    //   Strategy: no-op the launch entry (main cut) plus the three view-mounting methods
    //   (belt-and-braces in case some other path starts the activity). All four targets
    //   exist on both Fanqie and Hongguo (same 73532 baseline); a missing target degrades
    //   to a WARN like every other hook.
    // ─────────────────────────────────────────────────────────────────────────

    private fun installSplashAdHooks() {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"
        val splashActivity = "com.dragon.read.ad.openingscreenad.OpeningScreenADActivity"

        // 阻断热启动开屏广告 Activity 的启动入口（void no-op）
        hooks.install(
            id = "splash-ad-activity-open",
            requireVoid = true,
            method = resolver.findMethod(
                nsAd,
                "openOpeningScreenAdActivity",
                "android.content.Context",
                "com.dragon.read.report.PageRecorder"
            ),
            deoptimize = true,
            body = { /* 不调用 proceed，直接阻断 */ },
        )
        // 双保险：即使 Activity 被其他途径拉起，广告 View 也不会挂载
        hooks.install(
            id = "splash-ad-brand-view",
            requireVoid = true,
            deoptimize = true,
            method = resolver.findMethod(splashActivity, "showBrandAdView", "android.view.View"),
            body = { /* no-op */ },
        )
        hooks.install(
            id = "splash-ad-imc-view",
            requireVoid = true,
            deoptimize = true,
            method = resolver.findMethod(splashActivity, "showImcSplashView", "android.view.View"),
            body = { /* no-op */ },
        )
        hooks.install(
            id = "splash-ad-natural-view",
            requireVoid = true,
            deoptimize = true,
            method = resolver.findMethod(splashActivity, "showNaturalAdView", "android.view.View"),
            body = { /* no-op */ },
        )

        // ── 番茄侧的品牌开屏（补充闸门）──────────────────────────────────────
        //
        // 下面三个 OpeningScreenADActivity 的 hook 只覆盖**红果**的 Activity 路径。番茄实测
        // 不走它：热启动时启动的是 `com.dragon.read/.pages.splash.SplashActivity`。
        //
        // 番茄开屏的真正「根闸」在 installFullScreenAdHooks()（NsUtilsDependImpl.canShowScreenAd
        // + IActivityScreenAdManager 判定方法），实测已能拦住。下面这两个是针对品牌 TopView
        // 的补充闸门，用于覆盖根闸之外的品牌位展示路径（同样只针对被动展示，不影响用户主动激励）：
        //   - BrandTopViewDisplayStrategy.c(AbsActivity)Z：调用点反汇编可见其依次校验
        //     Activity 未 finishing、有网络、非基础模式、checkAdAvailable("splash_ad","Brand") 后
        //     返回是否展示品牌 TopView；强制 false 即不展示。
        //   - enableSeriesFeedTopViewAd()Z：系列 / 单列 TopView 的总开关。
        hooks.replaceBooleanFalse(
            id = "splash-brand-topview-strategy",
            method = resolver.findMethod(
                "com.dragon.read.ad.splash.BrandTopViewDisplayStrategy",
                "c",
                "com.dragon.read.base.AbsActivity"
            ),
            deoptimize = true,
        )
        hooks.replaceBooleanFalse(
            id = "splash-enable-series-feed-topview",
            method = resolver.findMethod(nsAd, "enableSeriesFeedTopViewAd"),
            deoptimize = true,
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 14. 补全遗漏广告链路（7.4.9.32 DEX 审计补齐）
    //
    //   覆盖原模块未覆盖或宿主新增的广告入口：
    //     - KMP ScreenAd（书城全屏/插屏广告，绕过旧 IActivityScreenAdManager）
    //     - 品牌 TopView 展示入口 & 摇一摇开屏
    //     - 阅读器底部 Banner、动态插入流广告、文内触碰广告、漫画/中插广告、
    //       本地书广告、离线假广告、看广告免广弹窗与「立即免广」浮条、下载挽留广告弹窗
    //     - 书城 Banner 广告占位（IBookMallAdMgr）与信息流推荐广告（FeedDrawAdManager）
    //     - 短剧完播贴片广告（PlayEndPatchAdServiceImpl）与短剧 Banner 依赖闸门
    //     - 听书广告深层闸门（AudioAdManager）与漫画广告依赖（NsComicAdDependImpl）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installExtendedAdHooks(
        splashOn: Boolean,
        bookmallOn: Boolean,
        readerOn: Boolean,
        audioComicOn: Boolean,
        seriesOn: Boolean,
    ) {
        val nsAd = "com.dragon.read.component.biz.impl.NsAdImpl"
        val nsAdDepend = "com.dragon.read.component.NsAdDependImpl"
        val expUtil = "com.dragon.read.reader.ad.experiment.ExperimentUtil"

        // ── 14a. KMP ScreenAd（新插屏/书城全屏广告）─────────────────────────
        if (bookmallOn) {
            hooks.replaceBooleanFalse(
                id = "kmp-screen-ad-enabled",
                method = resolver.findMethod(nsAd, "isScreenAdKmpEnabled"),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.install(
                id = "kmp-screen-ad-register-handler",
                requireVoid = true,
                method = resolver.findMethod(nsAd, "registerScreenAdResourceHandler"),
                deoptimize = true,
                body = { /* no-op: do not register KMP screen ad handler */ },
            )
            hooks.install(
                id = "kmp-screen-ad-preload",
                requireVoid = true,
                method = resolver.findUniqueMethodByArityAndReturn(
                    nsAd, arity = 1, returnTypeName = "void", methodName = "preloadScreenAdResources"
                ),
                deoptimize = true,
                body = { /* no-op */ },
            )
        }

        // ── 14b. TopView 展示兜底 & 开屏摇一摇 ──────────────────────────────
        if (splashOn) {
            hooks.replaceBooleanFalse(
                id = "brand-topview-show-main",
                method = resolver.findMethod(
                    nsAd, "showBrandTopViewIfNeed", "androidx.fragment.app.FragmentActivity", "boolean"
                ),
                deoptimize = true,
            )
            hooks.install(
                id = "brand-topview-reader-origin",
                requireVoid = true,
                method = resolver.findMethod(
                    nsAd,
                    "tryAddBrandSplashOriginAdForReader",
                    "String",
                    "com.dragon.reader.lib.ReaderClient",
                    "android.app.Activity"
                ),
                deoptimize = true,
                body = { /* no-op */ },
            )
            hooks.replaceBooleanFalse(
                id = "splash-shake-disable",
                method = resolver.findMethod(nsAd, "canOpenSplashShake"),
                deoptimize = true,
            )
        }

        // ── 14c. 阅读器 Banner / 免广弹窗 / 中插 / 动态流 / 离线假广告 / 本地书 ──
        if (readerOn) {
            hooks.replaceBooleanTrue(
                id = "reader-suppress-banner",
                method = resolver.findMethod(
                    nsAd,
                    "shouldSuppressReaderBanner",
                    "com.dragon.reader.lib.parserlevel.model.page.IDragonPage",
                    "com.dragon.reader.lib.parserlevel.model.page.IDragonPage"
                ),
                deoptimize = true,
            )
            hooks.install(
                id = "reader-request-banner-noop",
                requireVoid = true,
                method = resolver.findMethod(
                    nsAd,
                    "requestBannerIfNeed",
                    "String",
                    "com.dragon.reader.lib.ReaderClient",
                    "boolean"
                ),
                deoptimize = true,
                body = { /* no-op */ },
            )
            hooks.install(
                id = "reader-banner-view-null",
                method = resolver.findMethod(
                    nsAd,
                    "getReaderBannerView",
                    "com.dragon.read.component.biz.interfaces.NsReaderActivity",
                    "com.dragon.reader.lib.ReaderClient"
                ),
                deoptimize = true,
                body = { null },
            )
            hooks.replaceBooleanFalse(
                id = "banner-config-enable",
                method = resolver.findMethod(
                    "com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "enableBanner"
                ),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "banner-config-can-request",
                method = resolver.findMethod(
                    "com.dragon.read.ad.banner.manager.BannerAdConfigUtil",
                    "canRequestBanner"
                ),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "banner-tomato-request-strategy",
                method = resolver.findUniqueMethodByArityAndReturn(
                    "com.bytedance.tomato.reader_banner.strategy.BannerAdRequestStrategy",
                    arity = 1,
                    returnTypeName = "boolean"
                ),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.replaceBooleanFalse(
                id = "banner-tomato-show-strategy",
                method = resolver.findUniqueMethodByArityAndReturn(
                    "com.bytedance.tomato.reader_banner.strategy.BannerAdShowStrategy",
                    arity = 1,
                    returnTypeName = "boolean"
                ),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.install(
                id = "reader-inspire-noads-dialog-noop",
                requireVoid = true,
                method = resolver.findMethod(
                    nsAd,
                    "tryShow",
                    "com.dragon.read.component.biz.interfaces.NsReaderActivity",
                    "com.dragon.reader.lib.parserlevel.model.page.IDragonPage"
                ),
                deoptimize = true,
                body = { /* no-op: suppress InspireNoAdsDialog */ },
            )
            hooks.install(
                id = "reader-flow-tips-noop",
                requireVoid = true,
                method = resolver.findMethod(
                    nsAd,
                    "tryStartReaderFlowTips",
                    "com.dragon.read.component.biz.interfaces.NsReaderActivity"
                ),
                deoptimize = true,
                body = { /* no-op: suppress '立即免广' flow tips */ },
            )
            hooks.replaceBooleanFalse(
                id = "download-ad-dialog",
                method = resolver.findMethod(nsAd, "tryShowDownloadAdDialog"),
                deoptimize = true,
            )
            hooks.install(
                id = "reader-chapter-insert-ad-view-null",
                method = resolver.findUniqueMethodByArityAndReturn(
                    nsAd,
                    arity = 2,
                    returnTypeName = "android.view.ViewGroup",
                    methodName = "getChapterInsertAdView"
                ),
                deoptimize = true,
                body = { null },
            )
            hooks.replaceBooleanFalse(
                id = "nsad-enable-pub-book-ad",
                method = resolver.findMethod(nsAd, "enablePubBookAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanTrue(
                id = "nsad-disable-offline-fake-ad",
                method = resolver.findMethod(nsAd, "disableOfflineFakeAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "reader-local-book-load-ad",
                method = resolver.findMethod(
                    "com.dragon.read.reader.ad.ReaderAdManager",
                    "checkCanLoadAdInLocalBook",
                    "int"
                ),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "reader-depend-card-ad",
                method = resolver.findMethod(
                    nsAdDepend, "enableReadCardAd", "com.dragon.read.reader.model.SaaSBookInfo"
                ),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "reader-depend-local-front-ad",
                method = resolver.findMethod(nsAdDepend, "isLocalBookShowChapterFrontAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "reader-depend-local-middle-ad",
                method = resolver.findMethod(nsAdDepend, "isLocalBookShowChapterMiddleAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanTrue(
                id = "reader-depend-ad-free",
                method = resolver.findMethod(nsAdDepend, "readerIsAdFree"),
                deoptimize = true,
            )

            // 阅读流动态插入广告门面
            val dynFacade = "com.dragon.read.ad.dynamicrequest.facade.ReadFlowAdDynamicInsertFacade"
            hooks.replaceBooleanFalse(
                id = "reader-dynamic-insert-valid-ad",
                method = resolver.findMethod(dynFacade, "isExistValidAd"),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.install(
                id = "reader-dynamic-insert-model-null",
                method = resolver.findMethod(dynFacade, "getOneStopAdModel"),
                deoptimize = true,
                body = { null },
            )

            hooks.replaceBooleanFalse(
                id = "exp-enable-short-story-ad",
                method = resolver.findMethod(expUtil, "enableShortStoryAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanTrue(
                id = "exp-shield-svip-privilege-ad",
                method = resolver.findMethod(expUtil, "isShieldSVipPrivilegeAd"),
                deoptimize = true,
            )
            listOf(
                "exp-content-in-touch-ad" to "enableContentInTouchAd",
                "exp-innovation-ad" to "innovationAdSwitch",
                "exp-chapter-end-ec-center" to "chapterEndEcCenterSwitch",
                "exp-douyin-auth-free-ad-dialog" to "douyinAuthFreeAdDialogEnable",
            ).forEach { (id, fieldName) ->
                hooks.replaceBooleanFalse(
                    id = id,
                    method = resolver.findNoArgBooleanGetterReadingField(expUtil, fieldName),
                    deoptimize = true,
                    knownMissingOnMiss = true,
                )
            }
        }

        // ── 14d. 书城 Banner 广告占位 & 推荐流广告（IBookMallAdMgr / FeedDrawAdManager）──
        if (bookmallOn) {
            val bookMallImpls = resolver.findClassImplementingInterface(
                "com.dragon.read.ad.bookmall.IBookMallAdMgr"
            )
            for (cls in bookMallImpls) {
                val bannerModelMethod = resolver.findMethodBySignature(
                    cls.name,
                    "com.dragon.read.ad.bookmall.AdBannerHolder\$BookMallAdBannerModel",
                    "com.dragon.read.rpc.model.CellViewData"
                )
                if (bannerModelMethod != null) {
                    hooks.install(
                        id = "bookmall-banner-ad-null:${cls.name}",
                        method = bannerModelMethod,
                        deoptimize = true,
                        body = { null },
                    )
                }
            }

            val feedDraw = "com.dragon.read.ad.feeddraw.FeedDrawAdManager"
            hooks.install(
                id = "feed-draw-ad-null",
                method = resolver.findMethod(feedDraw, "getAd"),
                deoptimize = true,
                body = { null },
            )
            hooks.install(
                id = "feed-draw-ad-page-create-noop",
                requireVoid = true,
                method = resolver.findMethod(feedDraw, "onPageCreate"),
                deoptimize = true,
                body = { /* no-op */ },
            )
            hooks.install(
                id = "feed-draw-ad-video-change-noop",
                requireVoid = true,
                method = resolver.findMethod(feedDraw, "onVideoChange"),
                deoptimize = true,
                body = { /* no-op */ },
            )
        }

        // ── 14f. 短剧完播贴片 & 短剧 Banner 请求闸门 & 进度条/推荐流广告 ────────
        if (seriesOn) {
            hooks.replaceBooleanFalse(
                id = "nsad-enable-progress-ad",
                method = resolver.findMethod(nsAd, "enableProgressAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "nsad-enable-recommend-flow-ad",
                method = resolver.findMethod(nsAd, "enableRecommendFlowAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "play-end-patch-ad-enable",
                method = resolver.findMethod(
                    "com.dragon.read.ad.onestop.playendpatch.PlayEndPatchAdServiceImpl",
                    "enableBackPatchAd"
                ),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.replaceBooleanFalse(
                id = "series-banner-can-request",
                method = resolver.findMethod(
                    "com.dragon.read.ad.onestop.seriesbanner.impl.BannerDependImpl",
                    "canRequestSeriesBanner"
                ),
                deoptimize = true,
            )
            listOf(
                "exp-short-video-ad" to "shortVideoAdEnable",
                "exp-recommend-flow-ad" to "enableRecommendFlowAd",
            ).forEach { (id, fieldName) ->
                hooks.replaceBooleanFalse(
                    id = id,
                    method = resolver.findNoArgBooleanGetterReadingField(expUtil, fieldName),
                    deoptimize = true,
                    knownMissingOnMiss = true,
                )
            }
        }

        // ── 14g. 听书广告深层闸门 & 漫画广告依赖 ──────────────────────────────
        if (audioComicOn) {
            hooks.replaceBooleanFalse(
                id = "nsad-enable-sdk-patch-ad",
                method = resolver.findMethod(nsAd, "enableSdkPatchAd"),
                deoptimize = true,
            )
            hooks.replaceBooleanTrue(
                id = "audio-depend-ad-free",
                method = resolver.findMethod(nsAdDepend, "audioIsAdFree", "String"),
                deoptimize = true,
            )
            val audioAdMgr = "com.dragon.read.component.audio.impl.ui.ad.AudioAdManager"
            hooks.replaceBooleanFalse(
                id = "audio-mgr-infoflow-avail",
                method = resolver.findMethod(audioAdMgr, "checkInfoFlowAdAvailable", "String"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-mgr-infoflow-enable",
                method = resolver.findMethod(audioAdMgr, "checkInfoFlowAdEnable"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-mgr-patch-avail",
                method = resolver.findMethod(audioAdMgr, "checkPatchAdAvailable", "String"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-mgr-patch-enable",
                method = resolver.findMethod(audioAdMgr, "checkPatchAdEnable"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-mgr-patch-chapter-change",
                method = resolver.findMethod(audioAdMgr, "canShowPatchAdInChapterChange", "String"),
                deoptimize = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-mgr-intercept-play",
                method = resolver.findMethodIgnoringParams(audioAdMgr, "interceptStartPlay", "boolean"),
                deoptimize = true,
            )
            hooks.install(
                id = "audio-mgr-vip-dialog-noop",
                requireVoid = true,
                method = resolver.findMethod(audioAdMgr, "showVipPurchaseDialog", "String"),
                deoptimize = true,
                body = { /* no-op */ },
            )
            val fqAudioSvc = "com.dragon.read.ad.banner.impl.FanqieAudioAdServiceImpl"
            hooks.replaceBooleanFalse(
                id = "audio-svc-infoflow",
                method = resolver.findMethod(fqAudioSvc, "enableRequestAudioInfoFlowAd"),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.replaceBooleanFalse(
                id = "audio-svc-patch",
                method = resolver.findMethod(fqAudioSvc, "enableRequestAudioPatchAd"),
                deoptimize = true,
                knownMissingOnMiss = true,
            )

            val comicDepend = "com.dragon.read.component.NsComicAdDependImpl"
            hooks.replaceBooleanTrue(
                id = "comic-depend-is-vip",
                method = resolver.findMethod(comicDepend, "isVipUser"),
                deoptimize = true,
                knownMissingOnMiss = true,
            )
            hooks.install(
                id = "comic-depend-vip-dialog-noop",
                requireVoid = true,
                method = resolver.findMethod(comicDepend, "showVipDialog"),
                deoptimize = true,
                body = { /* no-op */ },
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 15. 统一弹窗队列广告/推广拦截（PopProxy，按设置页分类开关动态拼装名单）
    // ─────────────────────────────────────────────────────────────────────────

    private fun installPopupAdInterceptor() {
        val blockedPopIds = buildSet {
            if (flags.enabled(ModuleConfig.POP_BLOCK_UPDATE)) addAll(POP_UPDATE_IDS)
            if (flags.enabled(ModuleConfig.POP_BLOCK_SYSTEM_GUIDE)) addAll(POP_SYSTEM_GUIDE_IDS)
            if (flags.enabled(ModuleConfig.POP_BLOCK_WELFARE_BANNER)) addAll(POP_WELFARE_BANNER_IDS)
            if (flags.enabled(ModuleConfig.POP_BLOCK_ECOM_AD) || flags.enabled(ModuleConfig.AD_BOOKMALL_SCREEN)) {
                addAll(POP_ECOM_AD_IDS)
            }
            if (flags.enabled(ModuleConfig.UI_READER_NON_READING)) add("series_guide_bottom_banner")
            if (flags.enabled(ModuleConfig.UI_SEARCH_PURIFY)) add("search_ai_entrance_toast_guide")
        }
        if (blockedPopIds.isEmpty()) return

        val popProxy = resolver.findClass("com.dragon.read.pop.PopProxy") ?: return
        val iProps = resolver.findClass("com.dragon.read.pop.IProperties") ?: return
        val iListener = resolver.findClass("com.dragon.read.pop.IPopProxy\$IListener")
        val getIdMethod = runCatching {
            iProps.getDeclaredMethod("getID").apply { isAccessible = true }
        }.getOrNull() ?: return
        val getPrivateNameMethod = runCatching {
            iProps.getDeclaredMethod("getPrivateName").apply { isAccessible = true }
        }.getOrNull()
        val listenerInterceptMethod = runCatching {
            iListener?.getDeclaredMethod("intercept")?.apply { isAccessible = true }
        }.getOrNull()

        val targets = popProxy.declaredMethods.filter { m ->
            !m.isSynthetic &&
                m.parameterCount >= 5 &&
                m.parameterTypes.getOrNull(1) == iProps &&
                (m.name == "popup" || m.name == "enqueue\$utils_release")
        }
        if (targets.isEmpty()) {
            hooks.reportLoss("pop-proxy-ad-filter", "no core popup/enqueue overload found on PopProxy")
            return
        }
        for (m in targets) {
            val tag = "${m.name}/${m.parameterCount}/${m.returnType.simpleName}"
            hooks.install(
                id = "pop-proxy-ad-filter:$tag",
                method = m,
                deoptimize = true,
                body = { chain ->
                    val props = chain.args.getOrNull(1)
                    val popId = props?.let { runCatching { getIdMethod.invoke(it) as? String }.getOrNull() }
                    val privateName = props?.let {
                        runCatching { getPrivateNameMethod?.invoke(it) as? String }.getOrNull()
                    }
                    if ((popId != null && popId in blockedPopIds) ||
                        (privateName != null && privateName in blockedPopIds)
                    ) {
                        log.info("blocked popup via PopProxy($tag): id=$popId name=$privateName")
                        val listener = chain.args.getOrNull(3)
                        if (listener != null && listenerInterceptMethod != null) {
                            runCatching { listenerInterceptMethod.invoke(listener) }
                        }
                        null
                    } else {
                        chain.proceed()
                    }
                }
            )
        }
    }

    internal companion object {
        // Passively displayed positions; USER-INITIATED reward / coin positions are intentionally
        // absent. Additions must be justified by a call-site analysis of
        // `checkAdAvailable(position, source)` — see the derivation note further down.
        //
        // Audited against both supported versionCodes (73532 and 73732): every string below is
        // present in both APK string pools, so the filter keeps matching after an app update.
        //
        // `topview_main` / `topview_reader` used to be listed here, but neither string exists in
        // ANY version's string pool — they could never match. TopView is cut structurally instead,
        // by forcing NsAdImpl.checkCanShowTopViewInMainPage / checkCanShowTopViewInReader to false
        // (both verified to still have live call sites in 73732). Removing the dead entries changes
        // no behaviour.
        //
        // The second group below was derived by constant-flow analysis rather than by reading the
        // string pool: every position constant that actually reaches `checkAdAvailable` (including
        // through pass-through wrappers) was extracted, then each call site was disassembled to
        // classify it as a passive slot or a user-initiated flow. Both versionCodes reach the gate
        // with the same 29 constants, i.e. this was a long-standing coverage gap and not a
        // 7.3.7.32 regression. The gate is demonstrably live in production:
        //   "[INFO] blocked ad position=splash_ad source=Brand via lf3.a.checkAdAvailable"
        val BLOCKED_POSITIONS = setOf(
            // ── reader / main-page slots (v0.1 set) ──────────────────────────────
            "splash_ad",
            "page_front_ad",
            "page_middle_ad",
            "page_end_ad",
            "reader_banner",
            "reader_text_link_ad",
            "reader_disconnected_ad",
            "reader_ad_for_sati",
            "video_reader_ad",
            "series_pause_ad",
            // ── slots added in v0.6.0 from constant-flow evidence ───────────────
            // 评论列表原生广告（NscommunityadImpl.isSatisfyFreq 频控前置检查）
            "comment_list_ad",
            // 短剧评论广告（r63.b / l63.d）
            "series_comment_ad",
            // 故事 / 短篇插页广告（StoryAdController.tryTriggerStoryAdInsert）
            "story_ad",
            // 创作者广告（com.dragon.read.ad.util.s0 → Args 构造）
            "creator_ad",
            // 短视频进度条插入广告（a93.p；埋点名为 pos=progress_ad）
            "processed_ad",
            // 横屏短剧插入广告 / 横屏短剧暂停广告（w73.k、h83.a）
            "landscape_short_series_ad",
            "landscape_short_series_pause_ad",
            // 短剧信息流广告与短剧 banner（t83.l、BannerDependImpl.canRequestSeriesBanner）
            "short_series_ad",
            "short_series_banner",
            // 听书信息流 / 贴片广告（AudioAdManager.checkInfoFlowAdAvailable / checkPatchAdAvailable）
            "audio_info_flow_ad",
            "audio_patch_ad",
            // ── v0.8.2：红果推荐流广告 ──────────────────────────────────────────
            // 真机实测红果启动后走到 `checkAdAvailable("recommend_video", null)`，
            // 此前被记为 unlisted（未拦截）。定位依据：
            //   - 与 landscape_short_series_ad / series_comment_ad / story_ad /
            //     short_series_banner 等 8 个**已拦截**位置同在 checkAdAvailableByAbTest
            //     的同一张 switch 表里（番茄 lf3.a#b 与红果 yb3.a#b 均有，且偏移一致）
            //   - 调用点 e43.f 操作 OneStopAdModel（onVisible / onHolderSelected），
            //     属于信息流被动广告位，不是用户主动触发的激励流程
            // 两个宿主共用同一条常量，故只登记一份。
            "recommend_video",
            // ── v0.9.4：7.4.9.32 DEX 审计补齐 ───────────────────────────────────
            "intelligence_ad",
            "play_end_patch_ad",
            "inline_trigger_ad"
        )

        val POP_UPDATE_IDS = setOf(
            "force_upgrade_dialog",
            "official_upgrade_dialog",
            "gray_upgrade_dialog",
        )

        val POP_SYSTEM_GUIDE_IDS = setOf(
            "teen_mode_guide_bottom_pop",
            "douyin_bind_bottom_pop",
            "douyin_bind_bottom_pop_v2",
            "bookmall_douyin_auth_guide",
            "app_widget_guide_dialog",
            "book_store_widget_guide_dialog",
            "push_guide_bottom_pop",
            "bookmall_sign_in_popup",
            "annual_sign_bookmall",
            "add_bookshelf_guide_dialog",
            "bottom_tab_landing_guide",
        )

        val POP_WELFARE_BANNER_IDS = setOf(
            "polaris_common_top_banner",
            "polaris_double_top_banner",
            "polaris_modal_lynx_popup_dialog",
            "polaris_red_packet_split_guide_bar",
            "unknown_polaris_banner",
            "new_user_red_packet_top_banner",
            "new_user_take_cash_top_banner",
            "take_cash_small_bottom_banner",
            "withdraw_bottom_banner",
            "quick_money_challenge_top_banner",
            "reading_book_red_envelope_bottom_banner",
            "continue_piggy_bank_task_top_banner",
            "little_widget_redpacket_top_banner",
            "game_center_top_banner",
            "mini_game_top_banner",
            "live_streaming_top_banner",
            "local_life_top_banner",
            "play_games_guide_tips",
        )

        val POP_ECOM_AD_IDS = setOf(
            "bookmall_ad_popup",
            "watch_video_for_no_ad_dialog",
            "read_book_without_ad_privilege_dialog",
            "not_standard_ad_dialog",
            "ad_free_guide",
            "ad_free_signin_top_banner",
            "bookmall_ecom_popup",
            "bookmall_promotion_ecom_popup",
            "bookmall_ecom_auth_guidance",
            "bookmall_ecom_coupon_urge",
            "bookmall_ecom_qcpx_coupon",
            "bookmall_caijing_popup",
            "tt_ecom_marketing_popup",
            "ec_qcpx_coupon_push_popup",
            "vip_on_trail_dialog",
            "short_video_retention_popup_dialog",
            "exit_series_player_retention_staggered_popup",
        )

        /**
         * Positions that are **user-initiated reward / coin surfaces** — the user taps something
         * like "看视频得金币", "看视频免广告", "看视频解锁章节" and thereby asks for a video.
         *
         * These positions are deliberately allowed through the position filter so the original
         * reward flow remains usable. Every other position, including unknown future positions,
         * is blocked. The set also serves as the record of the call-site analysis below.
         *
         * Analysed call sites:
         *   - `reader_gold_coin_popup` — 金币弹窗
         *   - `video_tts_ad` / `video_voice_ad` — 听书激励入口（AudioInspireUtil.adUnavailable）
         *   - `video_reward_gift_ad` — 激励视频礼包
         *   - `video_reader_end_urge_update` — 看视频催更
         *   - 73967 复核补入的 9 个 video_* 见集合内注释
         */
        val PRESERVED_POSITIONS = setOf(
            "reader_gold_coin_popup",
            "video_tts_ad",
            "video_voice_ad",
            "video_reward_gift_ad",
            "video_reader_end_urge_update",
            // v0.8.2：把 checkAdAvailableByAbTest 表里剩下的金币 / 奖励位一次性登记齐全。
            // 这些名字里带 coin / reward，语义无歧义，都是"看广告换金币/奖励"的**用户主动**
            // 流程。登记进来是为了让意图显式化，而不是让它们绕过日志分类。
            "gold_coin_reward_box_other",
            "gold_coin_reward_box_welfare",
            "gold_coin_reward_dialog_ad_audio_page",
            "gold_coin_reward_dialog_ad_general",
            "gold_coin_reward_dialog_ad_open_treasure",
            "video_gold_coin_reward_dialog_audio_page",
            "video_gold_coin_reward_dialog_general",
            "video_gold_coin_reward_dialog_open_treasure",
            "listen_coin",
            "video_coin_ad",
            // 73967 复核：把 AB 表 (checkAdAvailableByAbTest) 里剩下未分类的 9 个 video_*
            // 一次性登记。判据是调用点证据，不是名字：
            //   - video_chapter_front  ← FanqieRewardAdRequestConfigServiceImpl（激励广告请求配置）
            //   - video_book_download  ← NsVipImpl#evaluateBookDownloadPrivilege（VIP 特权评估）
            //   - 其余 7 个只被配置查询引用（eg3.a#b/e、fs1.a#b/d、mv1.b#m），
            //     与 reader_gold_coin_popup 等同一族
            // 即「看视频解锁/换取某功能」的用户主动流程。
            "video_chapter_front",
            "video_chapter_middle",
            "video_book_download",
            "video_comic_book_download",
            "video_reader_ad_free_dialog",
            "video_reader_auto_page_turn",
            "video_reader_offline_reading",
            "video_reading_latest_chapter",
            "video_short_story"
        )

        // Position filtering is a hot path: retain the first few hits and periodic checkpoints
        // instead of writing three log channels and a status file on every invocation.
        const val POSITION_LOG_FIRST = 3
        const val POSITION_LOG_EVERY = 200

        // Splash attribution is OFF by default. Flipping this to true causes AttributionManager
        // to skip install-source reporting, which may affect compliance. Review before shipping.
        const val ENABLE_ATTRIBUTION_SPLASH_BYPASS = false
    }
}
