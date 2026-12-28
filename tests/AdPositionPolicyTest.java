import io.github.lovest20018.fanqiehook.hooks.AdHooks;
import io.github.lovest20018.fanqiehook.hooks.AdPositionPolicy;
import java.util.Set;

// Run with Java 17 against compileReleaseKotlin output and kotlin-stdlib.
class AdPositionPolicyTest {
    public static void main(String[] args) {
        var rewards = AdHooks.Companion.getPRESERVED_POSITIONS();
        var reader = Set.of("page_front_ad", "page_middle_ad", "page_end_ad", "reader_banner",
            "reader_text_link_ad", "reader_disconnected_ad", "reader_ad_for_sati",
            "video_reader_ad", "story_ad", "inline_trigger_ad");
        var groups = java.util.List.of(
            Set.of("splash_ad"),
            Set.of("comment_list_ad", "creator_ad", "intelligence_ad"),
            reader,
            Set.of("audio_patch_ad", "audio_info_flow_ad"),
            Set.of("series_pause_ad", "series_comment_ad", "processed_ad", "recommend_video",
                "landscape_short_series_ad", "landscape_short_series_pause_ad",
                "short_series_ad", "short_series_banner", "play_end_patch_ad"),
            Set.of("unknown", ""), rewards);
        if (!rewards.containsAll(Set.of("video_tts_ad", "video_reader_ad_free_dialog", "reader_gold_coin_popup")))
            throw new AssertionError("Missing reward slots");
        int checks = 0;
        for (int i = 0; i < 64; i++) {
            boolean all = (i & 32) != 0;
            var policy = new AdPositionPolicy((i & 1) != 0, (i & 2) != 0, (i & 4) != 0,
                (i & 8) != 0, (i & 16) != 0, all, rewards);
            for (int group = 0; group < groups.size(); group++) {
                for (String slot : groups.get(group)) {
                    boolean expected = all || (group < 5 && (i & (1 << group)) != 0);
                    if (policy.blocks(slot) != expected) throw new AssertionError(i + " " + slot);
                    checks++;
                }
            }
        }
        System.out.println("PASS " + checks + " checks, 64 configurations, " + rewards.size() + " reward slots");
    }
}
