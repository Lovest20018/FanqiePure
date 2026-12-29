package io.github.lovest20018.fanqiehook

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.service.XposedService
import io.github.lovest20018.fanqiehook.hooks.HostVersionProfile

/**
 * 番茄净化设置页（纯原生 Material 布局，零第三方 UI 依赖）。
 *
 * 通过 [ModuleSettingsApp] 绑定 libxposed API 102 `XposedService`，读写远程 SharedPreferences；
 * 改动保存后强停并重新打开番茄小说即可生效。
 */
class SettingsActivity : Activity(), ModuleSettingsApp.Observer {

    private data class PrefRow(
        val key: String,
        val switchView: Switch,
        val rowView: View,
    )

    private val prefRows = mutableListOf<PrefRow>()
    private val settingsApp get() = application as ModuleSettingsApp
    private var rendering = false
    private var darkMode = false

    private lateinit var statusDot: View
    private lateinit var statusPill: LinearLayout
    private lateinit var statusTitle: TextView
    private lateinit var statusHint: TextView
    private lateinit var hideLauncherSwitch: Switch
    private lateinit var launcherRow: View
    private lateinit var resetButton: View

    // Palette
    private var colorBg = 0
    private var colorSurface = 0
    private var colorBorder = 0
    private var colorDivider = 0
    private var colorTextPrimary = 0
    private var colorTextSecondary = 0
    private var colorTextMuted = 0
    private var colorAccent = 0
    private var colorAccentTrack = 0
    private var colorSwitchTrackOff = 0
    private var colorSwitchThumbOff = 0
    private var colorRipple = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        darkMode = (night == Configuration.UI_MODE_NIGHT_YES)
        setTheme(
            if (darkMode) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
        )
        super.onCreate(savedInstanceState)
        initPalette()
        configureSystemBars()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(30))
        }

        content.addView(buildHeroCard())

        statusHint = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTextColor(colorTextMuted)
            setPadding(dp(6), dp(10), dp(6), 0)
        }
        content.addView(statusHint)

        // 快捷操作栏
        content.addView(buildQuickActionsRow())

        // 1. 核心去广告
        addSectionHeader(content, "核心去广告")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.AD_SPLASH_TOPVIEW,
                        "开屏与首页 TopView 广告",
                        "拦截冷/热启动开屏、首页品牌 TopView 与开屏摇一摇"
                    ),
                    ItemSpec(
                        ModuleConfig.AD_BOOKMALL_SCREEN,
                        "书城、插屏与信息流广告",
                        "拦截书城广告弹窗、全屏插屏、书城横幅、推荐流、评论列表与创作者广告"
                    ),
                    ItemSpec(
                        ModuleConfig.AD_READER,
                        "阅读器广告（本地与在线）",
                        "过滤阅读器 TopView、横幅、中插和自然流广告。免广提示在「VIP 推广净化」中设置"
                    ),
                    ItemSpec(
                        ModuleConfig.AD_AUDIO_COMIC,
                        "听书广告",
                        "拦截听书信息流/贴片、防广告抢占播放"
                    ),
                    ItemSpec(
                        ModuleConfig.AD_SHORT_SERIES,
                        "短剧与短视频广告",
                        "拦截短剧暂停、完播贴片、短剧横幅、横屏插入和短视频推荐流广告"
                    ),
                    ItemSpec(
                        ModuleConfig.AD_BLOCK_REWARD_ALL,
                        "全部广告拦截（含激励和金币广告）",
                        "开启后接管上方五项，并拦截未知和激励广告位，可能影响视频解锁。关闭后恢复原选择"
                    ),
                )
            )
        )

        // 2. 底部导航栏精简
        addSectionHeader(content, "底部导航栏精简")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.TAB_HIDE_MALL,
                        "隐藏「商城」底栏",
                        "移除底栏电商商城入口（始终保留书城 / 书架 / 我的）"
                    ),
                    ItemSpec(
                        ModuleConfig.TAB_HIDE_WELFARE,
                        "隐藏「福利 / 金币」底栏",
                        "移除底栏领金币福利页入口"
                    ),
                    ItemSpec(
                        ModuleConfig.TAB_HIDE_SERIES,
                        "隐藏「短剧 / 剧场」底栏",
                        "移除底栏短剧入口，打造纯阅读模式"
                    ),
                    ItemSpec(
                        ModuleConfig.TAB_HIDE_COMMUNITY,
                        "隐藏「社区 / 圈子」底栏",
                        "移除底栏社区与 UGC 入口"
                    ),
                    ItemSpec(
                        ModuleConfig.TAB_HIDE_CATEGORY,
                        "隐藏「分类」底栏",
                        "移除底栏分类入口（书城顶部仍可找书）"
                    ),
                )
            )
        )

        // 3. 弹窗与横幅净化
        addSectionHeader(content, "弹窗与横幅净化")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.POP_BLOCK_UPDATE,
                        "屏蔽版本更新弹窗",
                        "拦截强制/正式/灰度更新提示与升级检查弹窗"
                    ),
                    ItemSpec(
                        ModuleConfig.POP_BLOCK_SYSTEM_GUIDE,
                        "屏蔽系统骚扰引导弹窗",
                        "拦截青少年模式、抖音绑定、桌面小组件、推送权限与签到弹窗"
                    ),
                    ItemSpec(
                        ModuleConfig.POP_BLOCK_WELFARE_BANNER,
                        "屏蔽福利 / 红包 / 游戏 / 直播横幅",
                        "拦截顶部/底部红包、提现挑战、小游戏、直播与本地生活横幅"
                    ),
                    ItemSpec(
                        ModuleConfig.POP_BLOCK_ECOM_AD,
                        "屏蔽商业化与电商弹窗",
                        "拦截电商营销、优惠券和退出挽留弹窗"
                    ),
                    ItemSpec(
                        ModuleConfig.POP_SERIES_PREFERENCE,
                        "屏蔽短剧兴趣偏好弹窗",
                        "拦截自动弹出的新用户兴趣选择与同类卡片，保留手动调整偏好的入口"
                    ),
                )
            )
        )

        // 4. 非阅读页面元素净化
        addSectionHeader(content, "非阅读页面净化")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.UI_BOOKSHELF_BANNER,
                        "隐藏书架顶部广告 / 活动 Banner",
                        "阻断书架页顶部 Banner 刷新与展示"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_BOOKSHELF_FEED,
                        "关闭书架下方推荐瀑布流",
                        "关闭书架底部的「猜你喜欢」推荐流，仅保留收藏书籍"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_BOOKMALL_PENDANT,
                        "隐藏书城悬浮挂件 / 浮球",
                        "屏蔽书城红包宝箱、小游戏激励挂件与 Lynx 浮窗"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_MALL_CHANNEL,
                        "隐藏书城顶部「商城」频道",
                        "从书城频道列表移除商城，底部导航栏的商城入口单独设置"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_EDITOR_FLOAT,
                        "隐藏橙色羽毛发布按钮",
                        "隐藏书城与「我的」页右下角悬浮发布入口，保留创作中心（部分搜索页入口限 ${HostVersionProfile.SUPPORTED_VERSION_LABEL}）"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_MINE_PURIFY,
                        "净化「我的」页推广板块",
                        "隐藏福利条、金币提现卡、直播和会员推广，以及游戏、钱包等入口。保留订单入口，部分布局仍显示「商城」"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_GOLD_COIN_PENDANT,
                        "隐藏全局「登录赚钱」金币悬浮球",
                        "屏蔽书城、书架、我的等页面右侧的金币盒子悬浮球与未登录金币弹窗"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_MINE_FEED,
                        "隐藏「我的」页底部推荐信息流",
                        "关闭「我的」页底部的瀑布流内容推荐"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_SEARCH_PURIFY,
                        "净化搜索页 AI 与 VIP 推广",
                        "隐藏搜索页 AI 悬浮球、Banner/搜索框 AI 入口及 VIP 推广卡片"
                    ),
                    ItemSpec(
                        ModuleConfig.UI_READER_NON_READING,
                        "去除阅读器内非阅读导流",
                        "隐藏小说页短剧导流浮条与阅读金币进度条（全书完与章末推荐页限 ${HostVersionProfile.SUPPORTED_VERSION_LABEL}）"
                    ),
                )
            )
        )

        addSectionHeader(content, "阅读器深度净化（通用）")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.READER_GIFT,
                        "隐藏章末送礼与打赏",
                        "移除章末送礼物和礼物榜入口，保留手动查看本章讨论"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_AUTO_REVIEW,
                        "屏蔽自动邀评与评分提示",
                        "关闭阅读和退出时的自动书评邀请，保留手动评论和主动跳转"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_FORUM,
                        "隐藏章末书圈推荐",
                        "隐藏本章讨论旁的书圈引导，保留讨论按钮和菜单中的书圈入口"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_PARAGRAPH,
                        "隐藏段评气泡与数量",
                        "隐藏正文段评气泡，保留选中文字发表评论（汇总计数仅限 ${HostVersionProfile.SUPPORTED_VERSION_LABEL}）"
                    ),
                )
            )
        )

        addSectionHeader(content, "阅读器深度净化（特版：${HostVersionProfile.SUPPORTED_VERSION_LABEL}）")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.READER_COIN_ENTRY,
                        "隐藏阅读器金币入口",
                        "隐藏正文页的「登录领金币」和「赚金币」入口"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_REVIEW_PREVIEW,
                        "隐藏章末热门书评与邀评卡片",
                        "收起章节末尾的书评预览与写书评引导"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_URGE,
                        "隐藏章末催更组合栏",
                        "隐藏末章催更栏。同栏的打卡、写想法和送礼等入口也会一起隐藏"
                    ),
                    ItemSpec(
                        ModuleConfig.READER_AUTHOR,
                        "隐藏作者有话说",
                        "跳过独立的作者寄语卡片，正文中的作者文字不受影响"
                    ),
                )
            )
        )

        // 5. VIP 推广净化
        addSectionHeader(content, "VIP 推广净化")
        content.addView(
            buildSwitchCard(
                listOf(
                    ItemSpec(
                        ModuleConfig.VIP_HIDE_TRIAL,
                        "隐藏 VIP 试用与免广推广",
                        "隐藏试用、看视频免广和阅读器「立即免广」等提示，不改变会员权益"
                    ),
                    ItemSpec(
                        ModuleConfig.VIP_HIDE_AUDIO_DIALOG,
                        "隐藏听书 VIP 购买提示",
                        "可能同时隐藏主动购买窗口，需要购买时请关闭"
                    ),
                    ItemSpec(
                        ModuleConfig.VIP_HIDE_COMIC_DIALOG,
                        "隐藏漫画 VIP 购买提示",
                        "可能同时隐藏主动购买窗口，需要购买时请关闭"
                    ),
                    ItemSpec(
                        ModuleConfig.VIP_HIDE_ENTRANCE,
                        "隐藏 VIP 推广入口与会员底栏",
                        "隐藏阅读器与广告区 VIP 引导、底部会员入口。部分版本仍会显示章末付费入口"
                    ),
                )
            )
        )

        // 6. 高级与调试
        addSectionHeader(content, "高级与调试")
        content.addView(buildAdvancedCard())

        // 7. 关于模块
        addSectionHeader(content, "关于模块")
        content.addView(buildAboutCard())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(colorBg)
            overScrollMode = View.OVER_SCROLL_ALWAYS
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(scroll)
    }

    override fun onStart() {
        super.onStart()
        settingsApp.observe(this)
    }

    override fun onStop() {
        settingsApp.observe(null)
        super.onStop()
    }

    override fun onServiceStateChanged(service: XposedService?, values: Map<String, Boolean>?, saving: Boolean) {
        val connected = values != null
        renderConnectionStatus(connected, service)
        if (saving) statusHint.text = "正在保存设置…"
        val state = values ?: ModuleConfig.DEFAULTS
        val all = state[ModuleConfig.AD_BLOCK_REWARD_ALL] == true
        rendering = true
        try {
            for (row in prefRows) {
                val managed = all && row.key in ModuleConfig.AD_CATEGORIES
                val editable = connected && !saving && !managed
                row.switchView.isChecked = managed || state[row.key] == true
                row.switchView.isEnabled = editable
                row.rowView.isEnabled = editable
                row.rowView.alpha = if (connected && !managed) 1f else 0.52f
            }
            resetButton.isEnabled = connected && !saving
            resetButton.alpha = if (connected) 1f else 0.52f
            refreshLauncher(saving)
        } finally {
            rendering = false
        }
    }

    private fun refreshLauncher(saving: Boolean) {
        val hidden = runCatching { LauncherIcon.isHidden(this) }.getOrNull()
        if (hidden != null) hideLauncherSwitch.isChecked = hidden
        hideLauncherSwitch.isEnabled = hidden != null && !saving
        launcherRow.isEnabled = hideLauncherSwitch.isEnabled
    }

    private fun renderConnectionStatus(connected: Boolean, service: XposedService?) {
        val pillBg = GradientDrawable().apply { cornerRadius = dp(12).toFloat() }
        val dotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }

        if (connected) {
            pillBg.setColor(0x2E22C55E)
            pillBg.setStroke(dp(1), 0x5522C55E)
            dotBg.setColor(0xFF4ADE80.toInt())
            val fw = runCatching {
                "${service?.frameworkName ?: "LSPosed"} API ${service?.apiVersion ?: 102}"
            }.getOrDefault("LSPosed API 102")
            statusTitle.text = "已激活 · $fw"
            statusTitle.setTextColor(0xFFDCFCE7.toInt())
            statusHint.text = "保存后请强停并重新打开番茄小说。桌面图标设置立即生效。"
        } else {
            pillBg.setColor(0x33F59E0B)
            pillBg.setStroke(dp(1), 0x66F59E0B)
            dotBg.setColor(0xFFFBBF24.toInt())
            statusTitle.text = if (service == null) "未检测到 LSPosed 服务" else "无法读取模块设置"
            statusTitle.setTextColor(0xFFFEF3C7.toInt())
            statusHint.text = "请先在 LSPosed 管理器中启用「番茄净化」并勾选作用域「番茄小说」，然后重新打开本页。"
        }
        statusPill.background = pillBg
        statusDot.background = dotBg
    }

    private fun initPalette() {
        if (darkMode) {
            colorBg = 0xFF100E12.toInt()
            colorSurface = 0xFF1A161D.toInt()
            colorBorder = 0xFF2D2530.toInt()
            colorDivider = 0xFF26202A.toInt()
            colorTextPrimary = 0xFFF5F3F7.toInt()
            colorTextSecondary = 0xFFB0A6B8.toInt()
            colorTextMuted = 0xFF8C8194.toInt()
            colorAccent = 0xFFFF6B5B.toInt()
            colorAccentTrack = 0xFF5C2324.toInt()
            colorSwitchTrackOff = 0xFF352E3A.toInt()
            colorSwitchThumbOff = 0xFFB0A6B8.toInt()
            colorRipple = 0x22FFFFFF
        } else {
            colorBg = 0xFFF7F4F4.toInt()
            colorSurface = 0xFFFFFFFF.toInt()
            colorBorder = 0xFFEBE3E3.toInt()
            colorDivider = 0xFFF2ECEC.toInt()
            colorTextPrimary = 0xFF1E1617.toInt()
            colorTextSecondary = 0xFF635456.toInt()
            colorTextMuted = 0xFF8A7A7C.toInt()
            colorAccent = 0xFFE63946.toInt()
            colorAccentTrack = 0xFFFBCAD0.toInt()
            colorSwitchTrackOff = 0xFFDDD4D5.toInt()
            colorSwitchThumbOff = 0xFFFFFFFF.toInt()
            colorRipple = 0x141E1617
        }
    }

    @Suppress("DEPRECATION")
    private fun configureSystemBars() {
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = if (Build.VERSION.SDK_INT >= 30) Color.TRANSPARENT else colorBg
            window.navigationBarColor = if (Build.VERSION.SDK_INT >= 30) Color.TRANSPARENT else colorBg
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.decorView.post {
                val controller = window.insetsController ?: return@post
                val lightFlags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                controller.setSystemBarsAppearance(if (darkMode) 0 else lightFlags, lightFlags)
            }
        } else if (!darkMode) {
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    private fun buildHeroCard(): View {
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF9E1B24.toInt(), 0xFFC82834.toInt(), 0xFFE6483F.toInt())
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), if (darkMode) 0x55FF8A7A else 0x33FFFFFF)
            }
            elevation = dp(4).toFloat()
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val iconView = ImageView(this).apply {
            setImageDrawable(applicationInfo.loadIcon(packageManager))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0x33000000)
            }
            clipToOutline = true
        }
        topRow.addView(
            iconView,
            LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(16) }
        )

        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(
            TextView(this).apply {
                text = getString(R.string.app_name)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(0xFFFFFFFF.toInt())
            }
        )
        val hostInfo = detectTargetHostVersion()
        titleCol.addView(
            TextView(this).apply {
                text = "v${getModuleVersionName()} · 番茄小说 $hostInfo"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(0xFFFCE4E4.toInt())
                setPadding(0, dp(3), 0, 0)
            }
        )
        topRow.addView(
            titleCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        hero.addView(topRow)

        statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(14), dp(8))
        }
        statusDot = View(this)
        statusPill.addView(
            statusDot,
            LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) }
        )
        statusTitle = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }
        statusPill.addView(statusTitle)
        hero.addView(
            statusPill,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        )
        return hero
    }

    private fun buildQuickActionsRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }

        val appInfoBtn = createActionChip("打开番茄应用信息") {
            openTargetAppSettings()
        }
        resetButton = createActionChip("恢复默认设置") {
            resetAllPreferences()
        }

        row.addView(
            appInfoBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        )
        row.addView(
            resetButton,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        return row
    }

    private fun createActionChip(label: String, onClick: () -> Unit): View {
        val tv = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorAccent)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            val shape = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(colorSurface)
                setStroke(dp(1), colorBorder)
            }
            background = RippleDrawable(ColorStateList.valueOf(colorRipple), shape, shape)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        return tv
    }

    private data class ItemSpec(val key: String, val title: String, val summary: String)

    private fun buildSwitchCard(items: List<ItemSpec>): View {
        val card = createCardContainer()
        items.forEachIndexed { index, item ->
            if (index > 0) card.addView(createDivider())
            val row = buildPrefSwitchRow(item)
            prefRows += row
            card.addView(row.rowView)
        }
        return card
    }

    private fun buildAdvancedCard(): View {
        val card = createCardContainer()
        val items = listOf(
            ItemSpec(
                ModuleConfig.ADV_HIDE_PACKAGES,
                "Java 层隐藏敏感包名",
                "对番茄隐藏 LSPosed / Magisk / Frida 与本模块包名"
            ),
            ItemSpec(
                ModuleConfig.ADV_LOG_EXEC,
                "记录宿主环境探测命令",
                "仅记录命中次数，不记录命令内容或调用栈"
            ),
            ItemSpec(
                ModuleConfig.ADV_BLOCK_EXEC,
                "拦截宿主环境探测命令",
                "将敏感探测命令替换为无害空指令（默认关）"
            ),
            ItemSpec(
                ModuleConfig.ADV_AUDIT_HITS,
                "开启 Hook 命中审计日志",
                "按规则统计调用次数，日志限频输出。调用次数不代表拦截成功次数"
            ),
            ItemSpec(
                ModuleConfig.ADV_REWARD_TRACE,
                "开启激励链追踪日志",
                "仅记录事件、时长和错误码，不保存任务标识或回调正文"
            ),
            ItemSpec(
                ModuleConfig.ADV_NET_AUDIT,
                "开启网络请求分类日志",
                "仅记录广告和任务等请求的类别与次数，不保存网址或查询参数"
            ),
        )
        items.forEachIndexed { index, item ->
            if (index > 0) card.addView(createDivider())
            val row = buildPrefSwitchRow(item)
            prefRows += row
            card.addView(row.rowView)
        }

        // 本地开关：隐藏桌面图标（直接修改 LauncherAlias，无需等待远程 prefs）
        card.addView(createDivider())
        val launcherSwitch = createStyledSwitch()
        hideLauncherSwitch = launcherSwitch
        launcherSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (rendering) return@setOnCheckedChangeListener
            val message = runCatching {
                LauncherIcon.setHidden(this, isChecked)
                if (isChecked) "已隐藏桌面图标，可从 LSPosed 模块页进入" else "已恢复桌面图标"
            }.getOrDefault("桌面图标设置失败，请重试")
            rendering = true
            try {
                refreshLauncher(false)
            } finally {
                rendering = false
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        launcherRow = buildGenericSwitchRow(
            title = "隐藏桌面图标",
            summary = "隐藏后仅从 LSPosed 管理器模块页点击进入本设置页",
            switchView = launcherSwitch
        )
        card.addView(launcherRow)
        return card
    }

    private fun buildAboutCard(): View {
        val card = createCardContainer()
        card.addView(
            buildInfoRow(
                title = "模块包名",
                summary = packageName,
                onClick = null
            )
        )
        card.addView(createDivider())
        card.addView(
            buildInfoRow(
                title = "作用域",
                summary = "仅作用于番茄小说（com.dragon.read），不含红果",
                onClick = null
            )
        )
        card.addView(createDivider())
        card.addView(
            buildInfoRow(
                title = "维护仓库",
                summary = REPO_URL,
                onClick = { openUrl(REPO_URL) }
            )
        )
        return card
    }

    private fun buildPrefSwitchRow(spec: ItemSpec): PrefRow {
        val sw = createStyledSwitch()
        sw.setOnCheckedChangeListener { _, isChecked ->
            if (rendering) return@setOnCheckedChangeListener
            settingsApp.save(mapOf(spec.key to isChecked))
        }
        val row = buildGenericSwitchRow(spec.title, spec.summary, sw)
        return PrefRow(spec.key, sw, row)
    }

    private fun buildGenericSwitchRow(
        title: String,
        summary: String,
        switchView: Switch
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = RippleDrawable(ColorStateList.valueOf(colorRipple), null, null)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (switchView.isEnabled) switchView.toggle()
            }
        }

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(
            TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(colorTextPrimary)
            }
        )
        textCol.addView(
            TextView(this).apply {
                text = summary
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(colorTextSecondary)
                setPadding(0, dp(3), dp(12), 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
        )

        row.addView(
            textCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        row.addView(
            switchView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return row
    }

    private fun buildInfoRow(title: String, summary: String, onClick: (() -> Unit)?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
            if (onClick != null) {
                background = RippleDrawable(ColorStateList.valueOf(colorRipple), null, null)
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(
            TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(colorTextPrimary)
            }
        )
        row.addView(
            TextView(this).apply {
                text = summary
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(if (onClick != null) colorAccent else colorTextSecondary)
                setPadding(0, dp(2), 0, 0)
            }
        )
        return row
    }

    private fun createStyledSwitch(): Switch {
        val thumbColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colorAccent, colorSwitchThumbOff)
        )
        val trackColors = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(colorAccentTrack, colorSwitchTrackOff)
        )
        return Switch(this).apply {
            thumbTintList = thumbColors
            trackTintList = trackColors
        }
    }

    private fun createCardContainer(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(colorSurface)
            setStroke(dp(1), colorBorder)
        }
        clipToOutline = true
    }

    private fun createDivider(): View = View(this).apply {
        setBackgroundColor(colorDivider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        }
    }

    private fun addSectionHeader(parent: LinearLayout, title: String) {
        parent.addView(
            TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(colorTextMuted)
                setPadding(dp(6), dp(18), dp(6), dp(8))
            }
        )
    }

    private fun resetAllPreferences() {
        settingsApp.save(ModuleConfig.DEFAULTS, reset = true)
    }

    private fun openTargetAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", ModuleConfig.TARGET_PACKAGE, null)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "未找到番茄小说应用信息页", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun getModuleVersionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "未知"
    }.getOrDefault("未知")

    @Suppress("DEPRECATION")
    private fun detectTargetHostVersion(): String = runCatching {
        val pi = packageManager.getPackageInfo(ModuleConfig.TARGET_PACKAGE, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
        "v${pi.versionName} ($code)"
    }.getOrDefault("未安装")

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private companion object {
        const val REPO_URL = "https://github.com/Lovest20018/FanqiePure"
    }
}
