import android.content.SharedPreferences;
import io.github.lovest20018.fanqiehook.*;
import io.github.lovest20018.fanqiehook.hooks.RequestCategory;
import java.lang.reflect.Proxy;
import java.util.*;

// Run with Java 17, compileReleaseKotlin output, kotlin-stdlib and android.jar.
class SettingsStoreTest {
    private static final Map<String, Boolean> cache = new HashMap<>();
    private static int failure;

    private static SharedPreferences.Editor editor() {
        var pending = new HashMap<String, Boolean>();
        return (SharedPreferences.Editor) Proxy.newProxyInstance(SettingsStoreTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.Editor.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "putBoolean":
                            pending.put((String) args[0], (Boolean) args[1]);
                            return proxy;
                        case "commit":
                            // libxposed 102 updates its in-process map before the remote call.
                            cache.putAll(pending);
                            if (failure == 2) throw new IllegalStateException("Disconnected");
                            return failure == 0;
                        default: throw new AssertionError(method);
                    }
                });
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }

    public static void main(String[] args) {
        var prefs = (SharedPreferences) Proxy.newProxyInstance(SettingsStoreTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, values) -> switch (method.getName()) {
                    case "getBoolean" -> cache.getOrDefault(values[0], (Boolean) values[1]);
                    case "contains" -> cache.containsKey(values[0]);
                    case "edit" -> editor();
                    default -> throw new AssertionError(method);
                });
        var defaults = ModuleConfig.INSTANCE.getDEFAULTS();
        check(defaults.size() == 44);
        for (String key : List.of(ModuleConfig.POP_SERIES_PREFERENCE, ModuleConfig.UI_MALL_CHANNEL,
                ModuleConfig.READER_COIN_ENTRY, ModuleConfig.UI_EDITOR_FLOAT)) check(defaults.get(key));
        var store = new SettingsStore(prefs);
        check(store.getConfirmed().equals(defaults));
        for (String key : defaults.keySet()) {
            var change = Map.of(key, !defaults.get(key));
            for (failure = 1; failure <= 2; failure++) {
                check(!store.save(change));
                check(cache.get(key) != defaults.get(key));
                check(store.getConfirmed().equals(defaults));
            }
            failure = 0;
            check(store.save(change));
            var expected = new HashMap<>(defaults);
            expected.putAll(change);
            check(store.getConfirmed().equals(expected));
            var flags = new Flags(null, prefs);
            for (String k : defaults.keySet()) check(flags.enabled(k) == expected.get(k));
            failure = 1;
            check(!store.save(defaults));
            check(store.getConfirmed().equals(expected));
            failure = 0;
            check(store.save(defaults));
            check(store.getConfirmed().equals(defaults));
        }
        var classifier = RequestCategory.INSTANCE;
        check("reward".equals(classifier.match("https://a.fqnovel.com/reward/123?device_id=123#secret")));
        check(classifier.match("https://a.fqnovel.com/page?task=reward") == null);
        check(classifier.match("https://a.example.com/reward") == null);
        check(classifier.match("bad url") == null);
        System.out.println("PASS 44 settings: failed commit, exception, retry, isolation, reset and URL privacy");
    }
}
