package io.github.lovest20018.fanqiehook.hooks

/** 每个广告位只属于一个分组。未知位与主动激励只受全拦截开关影响。 */
internal class AdPositionPolicy(
    splash: Boolean,
    bookmall: Boolean,
    reader: Boolean,
    audio: Boolean,
    series: Boolean,
    val blockAll: Boolean,
    private val rewards: Set<String>,
) {
    // 只在计算有效状态时应用总开关，不覆盖单项偏好。
    val splash = blockAll || splash
    val bookmall = blockAll || bookmall
    val reader = blockAll || reader
    val audio = blockAll || audio
    val series = blockAll || series

    fun blocks(position: String): Boolean = when {
        blockAll -> true
        position in rewards -> false
        position == "splash_ad" -> splash
        position in FEED_SLOTS -> bookmall
        position in READER_SLOTS -> reader
        position in AUDIO_SLOTS -> audio
        position in SERIES_SLOTS -> series
        else -> false
    }

    companion object {
        private val FEED_SLOTS = setOf("comment_list_ad", "creator_ad", "intelligence_ad")
        private val AUDIO_SLOTS = setOf("audio_info_flow_ad", "audio_patch_ad")
        private val SERIES_SLOTS = setOf(
            "series_pause_ad", "series_comment_ad", "processed_ad", "recommend_video",
            "landscape_short_series_ad", "landscape_short_series_pause_ad",
            "short_series_ad", "short_series_banner", "play_end_patch_ad",
        )
        private val READER_SLOTS = setOf(
            "page_front_ad",
            "page_middle_ad",
            "page_end_ad",
            "reader_banner",
            "reader_text_link_ad",
            "reader_disconnected_ad",
            "reader_ad_for_sati",
            "video_reader_ad",
            "story_ad",
            "inline_trigger_ad",
        )
    }
}
