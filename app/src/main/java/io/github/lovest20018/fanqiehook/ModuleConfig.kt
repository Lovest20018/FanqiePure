package io.github.lovest20018.fanqiehook

/**
 * 模块所有可视化开关的键名与默认值（模块设置页与宿主进程共用）。
 *
 * 通过 libxposed API 102 原生 `getRemotePreferences(PREF_FILE)` 跨进程同步，
 * 无需 WORLD_READABLE、无需 root 权限。
 */
object ModuleConfig {
    const val PREF_FILE = "fanqie_settings"
    const val TARGET_PACKAGE = "com.dragon.read"

    // ── 1. 核心去广告 ────────────────────────────────────────────────────────
    const val AD_SPLASH_TOPVIEW = "ad_splash_topview"
    const val AD_BOOKMALL_SCREEN = "ad_bookmall_screen"
    const val AD_READER = "ad_reader"
    const val AD_AUDIO_COMIC = "ad_audio_comic"
    const val AD_SHORT_SERIES = "ad_short_series"
    const val AD_BLOCK_REWARD_ALL = "ad_block_reward_all"

    // ── 2. 底部导航栏精简（始终保留书城 / 书架 / 我的）────────────────────────
    const val TAB_HIDE_WELFARE = "tab_hide_welfare"
    const val TAB_HIDE_SERIES = "tab_hide_series"
    const val TAB_HIDE_MALL = "tab_hide_mall"
    const val TAB_HIDE_COMMUNITY = "tab_hide_community"
    const val TAB_HIDE_CATEGORY = "tab_hide_category"

    // ── 3. 弹窗与横幅净化 ────────────────────────────────────────────────────
    const val POP_BLOCK_UPDATE = "pop_block_update"
    const val POP_BLOCK_SYSTEM_GUIDE = "pop_block_system_guide"
    const val POP_BLOCK_WELFARE_BANNER = "pop_block_welfare_banner"
    const val POP_BLOCK_ECOM_AD = "pop_block_ecom_ad"
    const val POP_SERIES_PREFERENCE = "pop_series_preference"

    // ── 4. 非阅读页面元素净化 ────────────────────────────────────────────────
    const val UI_BOOKSHELF_BANNER = "ui_bookshelf_banner"
    const val UI_BOOKSHELF_FEED = "ui_bookshelf_feed"
    const val UI_BOOKMALL_PENDANT = "ui_bookmall_pendant"
    const val UI_MALL_CHANNEL = "ui_mall_channel"
    const val UI_EDITOR_FLOAT = "ui_editor_float"
    const val UI_MINE_PURIFY = "ui_mine_purify"
    const val UI_GOLD_COIN_PENDANT = "ui_gold_coin_pendant"
    const val UI_MINE_FEED = "ui_mine_feed"
    const val UI_SEARCH_PURIFY = "ui_search_purify"
    const val UI_READER_NON_READING = "ui_reader_non_reading"

    // 阅读器深度净化
    const val READER_GIFT = "reader_gift"
    const val READER_COIN_ENTRY = "reader_coin_entry"
    const val READER_AUTO_REVIEW = "reader_auto_review"
    const val READER_REVIEW_PREVIEW = "reader_review_preview"
    const val READER_URGE = "reader_urge"
    const val READER_FORUM = "reader_forum"
    const val READER_AUTHOR = "reader_author"
    const val READER_PARAGRAPH = "reader_paragraph"

    // ── 5. VIP 推广净化 ──────────────────────────────────────────────────
    const val VIP_HIDE_TRIAL = "vip_hide_trial"
    const val VIP_HIDE_AUDIO_DIALOG = "vip_hide_audio_dialog"
    const val VIP_HIDE_COMIC_DIALOG = "vip_hide_comic_dialog"
    const val VIP_HIDE_ENTRANCE = "vip_hide_entrance"

    // ── 6. 高级与调试 ────────────────────────────────────────────────────────
    const val ADV_HIDE_PACKAGES = "adv_hide_packages"
    const val ADV_LOG_EXEC = "adv_log_exec"
    const val ADV_BLOCK_EXEC = "adv_block_exec"
    const val ADV_AUDIT_HITS = "adv_audit_hits"
    const val ADV_REWARD_TRACE = "adv_reward_trace"
    const val ADV_NET_AUDIT = "adv_net_audit"

    val AD_CATEGORIES = setOf(
        AD_SPLASH_TOPVIEW, AD_BOOKMALL_SCREEN, AD_READER, AD_AUDIO_COMIC, AD_SHORT_SERIES
    )

    val DEFAULTS: Map<String, Boolean> = linkedMapOf(
        // 核心去广告（默认全开，主动激励/金币广告默认保留）
        AD_SPLASH_TOPVIEW to true,
        AD_BOOKMALL_SCREEN to true,
        AD_READER to true,
        AD_AUDIO_COMIC to true,
        AD_SHORT_SERIES to true,
        AD_BLOCK_REWARD_ALL to false,

        // 底部导航栏精简
        TAB_HIDE_WELFARE to true,
        TAB_HIDE_SERIES to false,
        TAB_HIDE_MALL to true,
        TAB_HIDE_COMMUNITY to false,
        TAB_HIDE_CATEGORY to false,

        // 弹窗与横幅净化
        POP_BLOCK_UPDATE to true,
        POP_BLOCK_SYSTEM_GUIDE to true,
        POP_BLOCK_WELFARE_BANNER to true,
        POP_BLOCK_ECOM_AD to true,
        POP_SERIES_PREFERENCE to true,

        // 非阅读页面元素净化
        UI_BOOKSHELF_BANNER to true,
        UI_BOOKSHELF_FEED to true,
        UI_BOOKMALL_PENDANT to true,
        UI_MALL_CHANNEL to true,
        UI_EDITOR_FLOAT to true,
        UI_MINE_PURIFY to true,
        UI_GOLD_COIN_PENDANT to true,
        UI_MINE_FEED to false,
        UI_SEARCH_PURIFY to true,
        UI_READER_NON_READING to true,

        // 阅读器深度净化
        READER_GIFT to true,
        READER_COIN_ENTRY to true,
        READER_AUTO_REVIEW to true,
        READER_REVIEW_PREVIEW to true,
        READER_URGE to true,
        READER_FORUM to true,
        READER_AUTHOR to false,
        READER_PARAGRAPH to false,

        // VIP 推广净化
        VIP_HIDE_TRIAL to false,
        VIP_HIDE_AUDIO_DIALOG to false,
        VIP_HIDE_COMIC_DIALOG to false,
        VIP_HIDE_ENTRANCE to true,

        // 高级与调试
        ADV_HIDE_PACKAGES to true,
        ADV_LOG_EXEC to false,
        ADV_BLOCK_EXEC to false,
        ADV_AUDIT_HITS to false,
        ADV_REWARD_TRACE to false,
        ADV_NET_AUDIT to false,
    )

    fun defaultOf(key: String): Boolean = DEFAULTS[key] ?: false
}
