package io.github.lovest20018.fanqiehook.hooks

import io.github.lovest20018.fanqiehook.ClassResolver
import io.github.lovest20018.fanqiehook.Flags
import io.github.lovest20018.fanqiehook.HookManager
import io.github.lovest20018.fanqiehook.ModuleConfig
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 阅读器深度净化 hooks：
 *  - [installUniversal]：跨版本通用（章末送礼、自动邀评、章末书圈、段评气泡计数）
 *  - [installVersioned]：特版适配（金币入口、热门书评卡、催更组合栏、作者有话说、段评汇总计数）
 */
internal class ReaderInteractionHooks(
    private val hooks: HookManager,
    private val resolver: ClassResolver,
    private val flags: Flags,
) {
    private val dispatcher = "com.dragon.read.social.pagehelper.reader.dispatcher.CommunityReaderDispatcher"
    private val record = "com.dragon.read.reader.ReadingRecordHelper"

    /** 跨版本通用规则，不锁宿主版本号。 */
    fun installUniversal() {
        if (flags.enabled(ModuleConfig.READER_GIFT)) {
            // 原生 K1、末章组合栏及 KMP 的礼物动作共用此判断，不移除本章讨论。
            // 配合 NonReadingPurifyHooks 的 IChapterEndGiftConfig$$Impl / SsConfigMgr 双重拦截。
            val giftGate = resolver.findUniqueMethodByString(
                usingString = "chapter_end_gift_config_v631",
                returnTypeName = "boolean",
                paramTypeNames = listOf("java.lang.String"),
                isStatic = true,
            )
            hooks.replaceBooleanFalse("reader-gift", giftGate, deoptimize = true)
        }
        if (flags.enabled(ModuleConfig.READER_AUTO_REVIEW)) {
            val autoReview = resolver.findUniqueMethodByString(
                usingString = "该书已经评过分，不需要再弹",
                returnTypeName = "boolean",
                paramTypeNames = listOf("long"),
                declaredClassName = record,
                isStatic = false,
            )
            hooks.replaceBooleanFalse("reader-auto-review", autoReview, deoptimize = true)
            val autoReviewScene = resolver.findMethodBySignature(
                record,
                "boolean",
                "long",
                "com.dragon.read.social.bookcomment.BookCommentGuideSceneV737",
                "String",
            )
            hooks.replaceBooleanFalse("reader-auto-review-scene", autoReviewScene, deoptimize = true)
        }
        if (flags.enabled(ModuleConfig.READER_FORUM)) {
            val forumGate = resolver.findUniqueMethodByExactParamTypes(
                returnTypeName = "boolean",
                "com.dragon.read.saas.ugc.model.ReaderForumEntryType",
                isStatic = false,
                classNamePrefix = "com.dragon.read.social.pagehelper.reader.helper.",
            )
            hooks.installBooleanFilter("reader-chapter-forum", forumGate, deoptimize = true) {
                (it.firstOrNull() as? Enum<*>)?.name == "ItemCommentRightForum"
            }
        }
        if (flags.enabled(ModuleConfig.READER_PARAGRAPH)) {
            // 仅覆盖计数。保留账号设置、发评请求和手动打开的评论面板。
            val paraBubble = resolver.findUniqueMethodByExactParamTypes(
                returnTypeName = "int",
                "java.lang.String",
                "com.dragon.community.api.model.ParaIdeaDataModel",
                isStatic = true,
            )
            hooks.install("reader-para-bubble", paraBubble, deoptimize = true) { 0 }
        }
    }

    /** 仅在已核对的特版（7.4.9.32 / 7.5.1.32）上安装强混淆规则。 */
    fun installVersioned(profile: HostVersionProfile) {
        if (flags.enabled(ModuleConfig.READER_COIN_ENTRY)) {
            // 金币组件测量、绘制与点击共用这个判断，保留其他组件的原始结果。
            val widget = resolver.findClass(profile.coinWidgetClass)
            val enabled = exact(
                profile.coinGateOwner,
                profile.coinGateMethod,
                "boolean",
                "com.dragon.read.component.biz.interfaces.NsReaderActivity",
            )
            hooks.install(
                "reader-coin-entry",
                enabled?.takeIf { it.declaringClass == widget?.superclass },
                deoptimize = true,
            ) { chain ->
                if (widget?.isInstance(chain.thisObject) == true) false else chain.proceed()
            }
        }
        if (flags.enabled(ModuleConfig.READER_REVIEW_PREVIEW)) {
            hooks.replaceBooleanFalse(
                "reader-review-guide",
                exact(dispatcher, profile.reviewGuideMethod, "boolean", "String"),
                deoptimize = true,
            )
            skipLine(
                "reader-review-preview",
                profile.reviewPreviewMethod,
                profile.reviewPreviewType,
                profile.dispatcherLineSuper,
            )
        }
        if (flags.enabled(ModuleConfig.READER_URGE)) {
            skipLine("reader-urge", profile.urgeMethod, profile.urgeType, profile.dispatcherLineSuper)
        }
        if (flags.enabled(ModuleConfig.READER_AUTHOR)) {
            skipLine("reader-author", profile.authorMethod, profile.authorType, profile.dispatcherLineSuper)
        }
        if (flags.enabled(ModuleConfig.READER_PARAGRAPH)) {
            hooks.install(
                "reader-para-count",
                exact(profile.paraCountOwner, profile.paraCountMethod, "int", profile.paraCountParam),
                deoptimize = true,
            ) { 0 }
        }
    }

    private fun skipLine(id: String, name: String, lineType: String, expectedSuper: String) {
        val factory = exact(dispatcher, name, lineType, "String")?.takeIf {
            it.returnType.superclass?.name == expectedSuper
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
