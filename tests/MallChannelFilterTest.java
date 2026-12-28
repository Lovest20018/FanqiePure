import io.github.lovest20018.fanqiehook.hooks.MallChannelFilter;
import java.util.List;

class MallChannelFilterTest {
    public static final class Tab {
        public final String tabName;
        Tab(String title) { tabName = title; }
    }
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        var filter = MallChannelFilter.INSTANCE;
        var field = Tab.class.getField("tabName");
        var home = new Tab("推荐");
        var mall = new Tab("商城");
        var comic = new Tab("漫画");
        var tabs = List.of(home, mall, comic, new Tab(" 商城 "));
        var result = filter.filter(tabs, 2, field);
        check(result.getFirst() == 1 && result.getSecond().equals(List.of(home, comic)));
        check(tabs.size() == 4 && tabs.get(1) == mall);
        check(filter.filter(tabs, 1, field).getFirst() == 0);
        check(filter.filter(tabs, -1, field).getFirst() == 0);
        check(filter.filter(List.of(home, new Tab("商城小说")), 0, field) == null);
        check(filter.filter(List.of(mall), 0, field) == null);
        check(filter.filter(List.of(mall, new Tab(null)), 1, field) == null);
        check(filter.filter(List.of(mall, "unknown"), 0, field) == null);
        System.out.println("PASS mall channel selection, order, duplicates and fallback");
    }
}
