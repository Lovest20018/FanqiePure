import io.github.lovest20018.fanqiehook.hooks.HostVersionProfile;
import io.github.lovest20018.fanqiehook.hooks.PurifyTargets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

class PurifyTargetsTest {
    enum SampleEnum { A, B }
    static class Normal {
        private CharSequence title = "title";
        private SampleEnum kind = SampleEnum.A;
        static String global;
        boolean e(String value) { return true; }
        boolean e(Integer value) { return false; }
        static boolean e(Long value) { return false; }
    }
    static class ChildItem extends Normal {
        private int other = 1;
    }
    static class DupEnum {
        private SampleEnum a = SampleEnum.A;
        private SampleEnum b = SampleEnum.B;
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
        var child = new ChildItem();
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
        check(targets.findInstanceField(ChildItem.class, "title", CharSequence.class).get(child).equals("title"));
        check(targets.findInstanceField(ChildItem.class, "missing", CharSequence.class) == null);
        check(targets.uniqueInstanceFieldOfType(Normal.class, SampleEnum.class).get(normal) == SampleEnum.A);
        check(targets.uniqueInstanceFieldOfType(DupEnum.class, SampleEnum.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, String.class).invoke(normal, "").equals(true));
        check(targets.instanceMethod(Normal.class, "e", Boolean.class, String.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, Object.class) == null);
        check(targets.instanceMethod(Normal.class, "e", boolean.class, Long.class) == null);
        var p749 = HostVersionProfile.Companion.forVersion(74932L);
        var p751 = HostVersionProfile.Companion.forVersion(75132L);
        check(p749 != null && "7.4.9.32".equals(p749.getVersionName()));
        check(p751 != null && "7.5.1.32".equals(p751.getVersionName()));
        check(HostVersionProfile.Companion.forVersion(75200L) == null);
        System.out.println("PASS processor order, identity, missing fields, inheritance lookup, profiles and signature drift");
    }
}
