package io.github.lovest20018.fanqiehook.hooks

/**
 * 强依赖混淆类名/方法名的特版目标表。
 *
 * 仅收纳无法靠稳定接口、稳定字段或稳定字符串唯一锚定的入口；
 * 通用能力均已迁至无版本锁的动态定位路径。
 */
data class HostVersionProfile(
    val versionCode: Long,
    val versionName: String,
    // ── 阅读器深度净化（特版）──────────────────────────────────────────────
    val coinWidgetClass: String,
    val coinGateOwner: String,
    val coinGateMethod: String,
    val dispatcherLineSuper: String,
    val reviewGuideMethod: String,
    val reviewPreviewMethod: String,
    val reviewPreviewType: String,
    val urgeMethod: String,
    val urgeType: String,
    val authorMethod: String,
    val authorType: String,
    val paraCountOwner: String,
    val paraCountMethod: String,
    val paraCountParam: String,
    // ── 书末与章末推荐页（特版）────────────────────────────────────────────
    val bookEndProcessorIface: String,
    val bookEndProcessorStep: String,
    val bookEndProcessorFactoryOwner: String,
    val bookEndProcessorFactoryMethod: String,
    val bookEndExcludedProcessors: List<String>,
    val bookEndLineProvider: String,
    val bookEndLineMethod: String,
    val bookEndLineParam: String,
    val bookEndLineReturn: String,
    val bookEndLineOwners: List<String>,
    val chapterEndInterceptorParam: String,
    // ── 搜索页羽毛发布按钮（特版；书城与「我的」页已通用）──────────────────
    val searchEditorWidget: String,
    val searchEditorFactoryOwner: String,
    val searchEditorFactoryMethod: String,
    val searchEditorFactoryReturn: String,
) {
    companion object {
        const val SUPPORTED_VERSION_LABEL = "7.4.9.32 / 7.5.1.32"

        private val PROFILES: Map<Long, HostVersionProfile> = listOf(
            HostVersionProfile(
                versionCode = 74932L,
                versionName = "7.4.9.32",
                coinWidgetClass = "js6.v",
                coinGateOwner = "kt6.n",
                coinGateMethod = "j",
                dispatcherLineSuper = "yw6.b",
                reviewGuideMethod = "t2",
                reviewPreviewMethod = "Z1",
                reviewPreviewType = "com.dragon.read.social.comment.reader.d0",
                urgeMethod = "z1",
                urgeType = "yf7.h",
                authorMethod = "G1",
                authorType = "j47.m0",
                paraCountOwner = "com.dragon.community.impl.reader.w",
                paraCountMethod = "e",
                paraCountParam = "d37.m",
                bookEndProcessorIface = "e28.b",
                bookEndProcessorStep = "e28.d",
                bookEndProcessorFactoryOwner = "fx6.q0",
                bookEndProcessorFactoryMethod = "a",
                bookEndExcludedProcessors = listOf(
                    "com.dragon.read.reader.bookend.x0",
                    "wz6.d",
                    "ix6.a",
                ),
                bookEndLineProvider = "xw6.c",
                bookEndLineMethod = "h",
                bookEndLineParam = "xw6.v",
                bookEndLineReturn = "xw6.w",
                bookEndLineOwners = listOf("xw6.l", "xw6.x"),
                chapterEndInterceptorParam = "d28.b",
                searchEditorWidget = "com.dragon.read.component.biz.impl.bookmall.widge.b1",
                searchEditorFactoryOwner = "em5.c",
                searchEditorFactoryMethod = "v",
                searchEditorFactoryReturn = "em5.n",
            ),
            HostVersionProfile(
                versionCode = 75132L,
                versionName = "7.5.1.32",
                coinWidgetClass = "wt6.v",
                coinGateOwner = "com.dragon.read.polaris.widget.m",
                coinGateMethod = "j",
                dispatcherLineSuper = "ly6.b",
                reviewGuideMethod = "v2",
                reviewPreviewMethod = "l2",
                reviewPreviewType = "com.dragon.read.social.comment.reader.d0",
                urgeMethod = "O1",
                urgeType = "jh7.h",
                authorMethod = "R1",
                authorType = "w57.m0",
                paraCountOwner = "com.dragon.community.impl.reader.a0",
                paraCountMethod = "m",
                paraCountParam = "q47.m",
                bookEndProcessorIface = "c48.b",
                bookEndProcessorStep = "c48.d",
                bookEndProcessorFactoryOwner = "sy6.q0",
                bookEndProcessorFactoryMethod = "a",
                bookEndExcludedProcessors = listOf(
                    "com.dragon.read.reader.bookend.x0",
                    "k17.d",
                    "vy6.a",
                ),
                bookEndLineProvider = "ky6.c",
                bookEndLineMethod = "a",
                bookEndLineParam = "ky6.v",
                bookEndLineReturn = "ky6.w",
                bookEndLineOwners = listOf("ky6.l", "ky6.x"),
                chapterEndInterceptorParam = "b48.b",
                searchEditorWidget = "com.dragon.read.component.biz.impl.bookmall.widge.f1",
                searchEditorFactoryOwner = "jn5.c",
                searchEditorFactoryMethod = "A",
                searchEditorFactoryReturn = "jn5.n",
            ),
        ).associateBy { it.versionCode }

        fun forVersion(versionCode: Long): HostVersionProfile? = PROFILES[versionCode]
    }
}
