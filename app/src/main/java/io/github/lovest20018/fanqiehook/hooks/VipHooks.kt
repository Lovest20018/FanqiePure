package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig

class VipHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val flags: Flags,
) {

    fun installAll() {
        val unlockVip = flags.enabled(ModuleConfig.VIP_CLIENT_UNLOCK)
        val hideEntrance = flags.enabled(ModuleConfig.VIP_HIDE_ENTRANCE)
        if (unlockVip) {
            installPrivilegeManagerHooks()
            installKmpPrivilegeManagerHooks()
            installNsVipImplHooks()
        }
        if (hideEntrance) {
            // 章末付费 VIP 引导入口
            hooks.replaceBooleanFalse(
                id = "vip:hidePayVipInChapterEnd",
                method = resolver.findMethod(
                    "com.dragon.read.component.biz.impl.privilege.PrivilegeManager",
                    "showPayVipEntranceInChapterEnd"
                ),
                deoptimize = true
            )
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1. PrivilegeManager —— 会员判定的唯一收敛点
    // ─────────────────────────────────────────────────────────────────────────

    private fun installPrivilegeManagerHooks() {
        val pm = "com.dragon.read.component.biz.impl.privilege.PrivilegeManager"

        // 唯一一条 native 方法：Java 层没有实现，签名校验把它沉到了 native（Java2C 那套）。
        // LSPlant 挂在 ArtMethod 上，native 方法同样可挂；挂不上会走 WARN 而不是整体失败。
        hooks.replaceBooleanTrue(
            id = "vip:isVip",
            method = resolver.findMethod(pm, "isVip"),
            deoptimize = true
        )

        // 「当前账号是不是任意一种会员」：我的页、广告位判定都读它。
        hooks.replaceBooleanTrue(
            id = "vip:isAnyVip",
            method = resolver.findMethod(pm, "isAnyVip"),
            deoptimize = true
        )

        // 按子类型（Default / 听书 / 短剧…）判断会员：NsVipImpl.isVip(subType) 直接转调这里。
        // 方法名随版本漂移（7.4.3.32 为 `b(VipCommonSubType)`，7.4.9.32 漂到 `c(VipCommonSubType)`，
        // 原 `b` 变成无参方法），因此按稳定参数类型 `VipCommonSubType` + 返回 boolean 定位。
        hooks.replaceBooleanTrue(
            id = "vip:isVipBySubType",
            method = resolver.findMethodBySignature(
                pm,
                returnTypeName = "boolean",
                "com.dragon.read.rpc.model.VipCommonSubType"
            ) ?: resolver.findMethodIgnoringParams(pm, "b", returnTypeName = "boolean"),
            deoptimize = true
        )

        // 免广告特权簇（7.4.9.32 DEX 核验：hasNoAdFollAllScene 被广告模块调用 34 处，
        // hasNoAdForShortSeries 21 处，isNoAd 10 处，覆盖动态插入流广告、完播贴片、
        // 段内触碰广告、漫画/中插广告、短剧 SDK 广告与品牌 TopView）。
        listOf(
            "hasNoAdPrivilege",
            "hasNoAdFollAllScene",
            "hasNoAdForShortSeries",
            "hasNoAdReadConsumptionPrivilege",
            "isForeverNoAd",
            "adVipAvailable",
        ).forEach { name ->
            hooks.replaceBooleanTrue(
                id = "vip:$name",
                method = resolver.findMethod(pm, name),
                deoptimize = true
            )
        }

        hooks.replaceBooleanTrue(
            id = "vip:isNoAd",
            method = resolver.findMethod(pm, "isNoAd", "String"),
            deoptimize = true
        )

        // 权益类：每条都是 `hasPrivilege("<权益id>")` 的包装，native 查表。
        // 逐个放行，比只挂 hasPrivilege 更稳（后者是 native，参数是权益 id 字符串）。
        val privileges = listOf(
            "hasReadPaidBookPrivilege",      // 付费书阅读
            "hasTtsPrivilege",               // 听书
            "hasTtsNaturePrivilege",         // 听书（原生音色）
            "hasTtsConsumptionPrivilege",    // 听书（时长包）
            "hasAutoPagePrivilege",          // 自动翻页
            "hasOfflineReadingPrivilege",    // 离线阅读
            "hasVipShortSeriesPrivilege",    // 会员短剧
            "hasInspireBookPrivilege"        // 激励书
        )
        privileges.forEach { name ->
            hooks.replaceBooleanTrue(
                id = "vip:$name",
                method = resolver.findMethod(pm, name),
                deoptimize = true
            )
        }

        // 带书 id / 场景参数的权益判断。
        hooks.replaceBooleanTrue(
            id = "vip:hasBookDownloadPrivilege",
            method = resolver.findMethod(pm, "hasBookDownloadPrivilege", "String"),
            deoptimize = true
        )
        hooks.replaceBooleanTrue(
            id = "vip:hasLocalOfflineReadPrivilege",
            method = resolver.findMethod(pm, "hasLocalOfflineReadPrivilege", "String"),
            deoptimize = true
        )
        hooks.replaceBooleanTrue(
            id = "vip:gotLocalOfflineReadPrivilege",
            method = resolver.findMethod(pm, "gotLocalOfflineReadPrivilege", "String"),
            deoptimize = true
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1b. KMP PrivilegeManager（7.4.9.32 新增的 KMP 会员/免广判定层）
    //
    //   PrivilegeManager#b()/#c(VipCommonSubType) 与 KMP 页面（KMP 漫画/听书/阅读器）
    //   在 isKmpEnabled() 为真时会直接查询 IKmpPrivilegeManager 实现类（7.4.9.32 为
    //   com.dragon.read.kmp.vip.impl.privilege.v）。按接口动态定位，避免随版本改名失效。
    // ─────────────────────────────────────────────────────────────────────────

    private fun installKmpPrivilegeManagerHooks() {
        val iface = "com.dragon.read.component.biz.api.kmp.vip.IKmpPrivilegeManager"
        val impls = resolver.findClassImplementingInterface(iface)
        for (cls in impls) {
            listOf(
                "isVip",
                "isAnyVip",
                "hasNoAdPrivilege",
                "hasNoAdFollAllScene",
                "hasReadPaidBookPrivilege",
            ).forEach { name ->
                hooks.replaceBooleanTrue(
                    id = "vip:kmp:$name",
                    method = resolver.findMethod(cls.name, name),
                    deoptimize = true,
                    knownMissingOnMiss = true,
                )
            }
            // 按 subType int 判定会员（7.4.9.32 为 De(int)Z），按唯一 (int)Z 签名定位。
            val subTypeMethod = resolver.findMethodBySignature(cls.name, "boolean", "int")
            if (subTypeMethod != null) {
                hooks.replaceBooleanTrue(
                    id = "vip:kmp:isVipBySubType",
                    method = subTypeMethod,
                    deoptimize = true,
                )
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. NsVipImpl —— 上层包装
    // ─────────────────────────────────────────────────────────────────────────

    private fun installNsVipImplHooks() {
        val impl = "com.dragon.read.component.biz.impl.NsVipImpl"

        // isNormalUser = !isVip。放行 VIP 时它必须转成 false，否则「我的」页会同时出现
        // 会员态与非会员态两套 UI。
        hooks.replaceBooleanFalse(
            id = "vip:isNormalUser",
            method = resolver.findMethod(impl, "isNormalUser"),
            deoptimize = true
        )

        hooks.replaceBooleanTrue(
            id = "vip:nsIsVip",
            method = resolver.findMethodIgnoringParams(impl, "isVip", returnTypeName = "boolean"),
            deoptimize = true
        )

        // 阅读 / 听书 / 已购判定。
        // canReadPaidBook / canReadPaidBookEnhance 的参数类型是混淆过的（dw3.f / boolean），
        // 按名字 + 返回类型定位，不锁参数签名。
        listOf(
            "canReadPaidBook",
            "canReadPaidBookEnhance",
            "canListenPaidBook"
        ).forEach { name ->
            hooks.replaceBooleanTrue(
                id = "vip:$name",
                method = resolver.findMethodIgnoringParams(impl, name, returnTypeName = "boolean"),
                deoptimize = true
            )
        }

        hooks.replaceBooleanTrue(
            id = "vip:isBuyPaidBook",
            method = resolver.findMethod(impl, "isBuyPaidBook", "String"),
            deoptimize = true
        )
    }
}
