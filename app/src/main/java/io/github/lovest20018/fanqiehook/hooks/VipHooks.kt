package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig

/** 仅控制推广界面。试用弹窗复用 AdHooks 的 PopProxy，避免重复注册。 */
class VipHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val flags: Flags,
) {
    fun installAll() {
        if (flags.enabled(ModuleConfig.VIP_HIDE_ENTRANCE)) {
            val owner = "com.dragon.read.component.biz.impl.NsVipImpl"
            hooks.replaceBooleanFalse(
                "hide-vip-entrance",
                resolver.findMethod(owner, "canShowVipEntranceHere",
                    "com.dragon.read.component.biz.api.data.VipEntrance"),
                deoptimize = true
            )
            hooks.replaceBooleanFalse(
                "hide-vip-entrance-in-ad",
                resolver.findMethod(owner, "canShowVipEntranceInAd"),
                deoptimize = true
            )
        }
        if (flags.enabled(ModuleConfig.VIP_HIDE_AUDIO_DIALOG)) {
            hooks.install(
                "vip:audio-dialog",
                resolver.findMethod("com.dragon.read.component.audio.impl.ui.ad.AudioAdManager",
                    "showVipPurchaseDialog", "String"),
                requireVoid = true
            ) { null }
        }
        if (flags.enabled(ModuleConfig.VIP_HIDE_COMIC_DIALOG)) {
            hooks.install(
                "vip:comic-dialog",
                resolver.findMethod("com.dragon.read.component.NsComicAdDependImpl", "showVipDialog"),
                requireVoid = true
            ) { null }
        }
    }
}
