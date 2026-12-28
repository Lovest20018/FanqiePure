package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 番茄 7.4.9.32。只过滤展示判断或允许返回空的单行工厂，不截断章节处理链。 */
internal class ReaderInteractionHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val flags: Flags,
) {
    private val dispatcher = "com.dragon.read.social.pagehelper.reader.dispatcher.CommunityReaderDispatcher"
    private val helper = "com.dragon.read.social.pagehelper.reader.helper."
    private val record = "com.dragon.read.reader.ReadingRecordHelper"

    fun installAll() {
        if (flags.enabled(ModuleConfig.READER_COIN_ENTRY)) {
            // 金币组件测量、绘制与点击共用这个判断，保留其他组件的原始结果。
            val widget = resolver.findClass("js6.v")
            val enabled = exact("kt6.n", "j", "boolean",
                "com.dragon.read.component.biz.interfaces.NsReaderActivity")
            hooks.install("reader-coin-entry", enabled?.takeIf { it.declaringClass == widget?.superclass },
                deoptimize = true) { chain ->
                if (widget?.isInstance(chain.thisObject) == true) false else chain.proceed()
            }
        }
        if (flags.enabled(ModuleConfig.READER_GIFT)) {
            // 原生 K1、末章组合栏及 KMP 的礼物动作共用此判断，不移除本章讨论。
            hooks.replaceBooleanFalse("reader-gift", exact("nc7.u1", "h", "boolean", "String", static = true), true)
        }
        if (flags.enabled(ModuleConfig.READER_AUTO_REVIEW)) {
            hooks.replaceBooleanFalse("reader-auto-review", exact(record, "c", "boolean", "long"), true)
            hooks.replaceBooleanFalse("reader-auto-review-scene", exact(record, "d", "boolean",
                "long", "com.dragon.read.social.bookcomment.BookCommentGuideSceneV737", "String"), true)
        }
        if (flags.enabled(ModuleConfig.READER_REVIEW_PREVIEW)) {
            // ja7.d 在引导判断为 false 后还能回落到热门书评，所以两条路径都要处理。
            hooks.replaceBooleanFalse("reader-review-guide", exact(dispatcher, "t2", "boolean", "String"), true)
            skipLine("reader-review-preview", "Z1", "com.dragon.read.social.comment.reader.d0")
        }
        if (flags.enabled(ModuleConfig.READER_URGE)) {
            skipLine("reader-urge", "z1", "yf7.h")
        }
        if (flags.enabled(ModuleConfig.READER_FORUM)) {
            val type = "com.dragon.read.saas.ugc.model.ReaderForumEntryType"
            hooks.installBooleanFilter("reader-chapter-forum", exact(helper + "b6", "b", "boolean", type), true) {
                (it.firstOrNull() as? Enum<*>)?.name == "ItemCommentRightForum"
            }
        }
        if (flags.enabled(ModuleConfig.READER_AUTHOR)) {
            skipLine("reader-author", "G1", "j47.m0")
        }
        if (flags.enabled(ModuleConfig.READER_PARAGRAPH)) {
            // 仅覆盖计数。保留账号设置、发评请求和手动打开的评论面板。
            hooks.install("reader-para-bubble", exact("rv2.c", "a", "int", "String",
                "com.dragon.community.api.model.ParaIdeaDataModel", static = true), true) { 0 }
            hooks.install("reader-para-count", exact("com.dragon.community.impl.reader.w", "e", "int",
                "d37.m"), true) { 0 }
        }
    }

    private fun skipLine(id: String, name: String, lineType: String) {
        val factory = exact(dispatcher, name, lineType, "String")?.takeIf {
            it.returnType.superclass?.name == "yw6.b"
        }
        hooks.install(id, factory, deoptimize = true) { null }
    }

    private fun exact(
        owner: String, name: String, result: String, vararg params: String, static: Boolean = false
    ): Method? = runCatching {
        resolver.findMethod(owner, name, *params)?.takeIf {
            it.declaringClass.name == owner && it.returnType.name == result &&
                !it.isSynthetic && Modifier.isStatic(it.modifiers) == static
        }
    }.getOrNull()
}
