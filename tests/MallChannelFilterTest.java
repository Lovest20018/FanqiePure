import io.github.lovest20018.fanqiehook.hooks.MallChannelFilter;
import java.util.List;
import java.util.Set;

// Run with Java 17 (-encoding UTF-8), compileReleaseKotlin output and kotlin-stdlib.
class MallChannelFilterTest {
    public static final class Tab {
        public final String tabName;
        public final int tabType;
        Tab(String title) { this(title, 0); }
        Tab(String title, int type) { tabName = title; tabType = type; }
    }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        var filter = MallChannelFilter.INSTANCE;
        var nameField = Tab.class.getField("tabName");
        var typeField = Tab.class.getField("tabType");
        var ecomTypes = Set.of(16, 201);

        var home = new Tab("推荐", 2);
        var mall = new Tab("商城", 16);
        var comic = new Tab("漫画", 9);
        var tabs = List.of(home, mall, comic, new Tab(" 商城 ", 0));
        var result = filter.filter(tabs, 2, nameField, typeField, ecomTypes);
        check(result.getFirst() == 1 && result.getSecond().equals(List.of(home, comic)));
        check(tabs.size() == 4 && tabs.get(1) == mall);
        check(filter.filter(tabs, 1, nameField, typeField, ecomTypes).getFirst() == 0);
        check(filter.filter(tabs, -1, nameField, typeField, ecomTypes).getFirst() == 0);

        // Icon-only tab (tabName == null) must NOT abort filtering of mall tabs.
        var iconTab = new Tab(null, 50);
        var withIcon = filter.filter(List.of(home, mall, iconTab), 2, nameField, typeField, ecomTypes);
        check(withIcon != null && withIcon.getFirst() == 1 && withIcon.getSecond().equals(List.of(home, iconTab)));

        // Mall tab matched by tabType even when renamed or icon-only.
        var renamedMall = new Tab("严选好物", 16);
        var iconMall = new Tab(null, 201);
        var byType = filter.filter(List.of(home, renamedMall, iconMall, comic), 3, nameField, typeField, ecomTypes);
        check(byType != null && byType.getFirst() == 1 && byType.getSecond().equals(List.of(home, comic)));

        // Non-mall tabs, all-removed fallback, and unexpected element type fallback.
        check(filter.filter(List.of(home, new Tab("商城小说", 3)), 0, nameField, typeField, ecomTypes) == null);
        check(filter.filter(List.of(mall), 0, nameField, typeField, ecomTypes) == null);
        check(filter.filter(List.of(mall, "unknown"), 0, nameField, typeField, ecomTypes) == null);
        System.out.println("PASS mall channel selection, order, null title, tabType, duplicates and fallback");
    }
}
