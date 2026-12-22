package vi.modid.core;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Folds loose settings into dropdowns so long lists read well. Setting ids and values are not touched. */
public final class SettingsTidy {
    private static final Pattern POSITION = Pattern.compile("^(.*_)?(x|y|scale)$");
    private static final int LONG_LIST = 8;

    private SettingsTidy() {}

    public static void apply() {
        for (Feature f : FeatureRegistry.all()) tidy(f.settings());
    }

    private static void tidy(List<Setting<?>> settings) {
        boolean isLong = settings.stream().filter(s -> s.group() == null).count() > LONG_LIST;
        if (isLong) {
            fold(settings, "menu_alerts", "Alerts and sound", 3, s -> !(s instanceof Setting.Action)
                    && (s.id().contains("sound") || s.id().contains("alert") || s.id().equals("volume")
                    || s.id().equals("screen")));
        }
        fold(settings, "menu_position", "Position and size", 2,
                s -> s instanceof Setting.Slider && POSITION.matcher(s.id()).matches());
        if (isLong) {
            fold(settings, "menu_reset", "Reset and refresh", 2, s -> s instanceof Setting.Action
                    && (s.id().startsWith("reset") || s.id().startsWith("refresh") || s.id().startsWith("reload")
                    || s.id().startsWith("forget") || s.id().startsWith("clear") || s.id().startsWith("update")));
            fold(settings, "menu_debug", "Debug", 2, s -> s.id().contains("debug") || s.id().equals("route_log"));
        }
    }

    /** Moves the matching loose settings to the end, under a new dropdown. */
    private static void fold(List<Setting<?>> settings, String id, String name, int atLeast, Predicate<Setting<?>> match) {
        List<Setting<?>> found = new ArrayList<>();
        for (Setting<?> s : settings) {
            if (s.group() == null && !(s instanceof Setting.Group) && match.test(s)) found.add(s);
        }
        if (found.size() < atLeast) return;
        Setting.Group group = new Setting.Group(id, name);
        settings.removeAll(found);
        settings.add(group);
        for (Setting<?> s : found) {
            s.setGroup(group);
            settings.add(s);
        }
    }
}
