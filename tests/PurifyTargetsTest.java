import io.github.lovest20018.fanqiehook.hooks.PurifyTargets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

class PurifyTargetsTest {
    static class Normal {
        private CharSequence title = "title";
        static String global;
        boolean e(String value) { return true; }
        boolean e(Integer value) { return false; }
        static boolean e(Long value) { return false; }
    }
    static class End {}
    static class Recommend {}
    static class Layout extends End {}

    static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        var targets = PurifyTargets.INSTANCE;
        var normal = new Normal();
        var layout = new Layout();
        var list = Arrays.asList(normal, new End(), layout, null, normal, new Recommend());
        Set<Class<?>> excluded = Set.of(End.class, Recommend.class);
        var result = targets.withoutProcessors(list, excluded);
        check(result.equals(Arrays.asList(normal, layout, null, normal)));
        check(list.size() == 6 && list.get(1) instanceof End);
        check(targets.withoutProcessors(result, excluded) == result);
        check(targets.withoutProcessors(List.of(new End()), excluded).isEmpty());
        check(targets.instanceField(Normal.class, "title", CharSequence.class).get(normal).equals("title"));
        check(targets.instanceField(Normal.class, "missing", String.class) == null);
        check(targets.instanceField(Normal.class, "title", String.class) == null);
        check(targets.instanceField(Normal.class, "global", String.class) == null);
        check(targets.instanceField(null, "a", String.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, String.class).invoke(normal, "").equals(true));
        check(targets.instanceMethod(Normal.class, "e", Boolean.class, String.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, Object.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, Long.class) == null);
        System.out.println("PASS processor order, identity, missing fields, overloads and signature drift");
    }
}
