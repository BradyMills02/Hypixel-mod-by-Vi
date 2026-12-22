package vi.modid.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class FeatureRegistry {
    private static final List<Feature> FEATURES = new ArrayList<>();

    private FeatureRegistry() {}

    public static <F extends Feature> F register(F feature) {
        FEATURES.add(feature);
        return feature;
    }

    public static List<Feature> all() { return FEATURES; }

    /** Features in a category; if sub is non-null, only that subcategory. */
    public static List<Feature> in(Category category, String sub) {
        List<Feature> out = new ArrayList<>();
        for (Feature f : FEATURES) {
            if (f.category() != category) continue;
            if (sub != null && !sub.equals(f.subcategory())) continue;
            if (hidden(f)) continue;
            out.add(f);
        }
        return out;
    }

    /** True if this feature is an unfinished placeholder and the user has asked to hide those. */
    private static boolean hidden(Feature f) {
        return f.description().startsWith("(placeholder)")
                && Features.MISC_SETTINGS != null && Features.MISC_SETTINGS.hideBrokenFeatures.get();
    }

    /**
     * Features whose name, description, tab or any setting name contains every word of the query (case ignored),
     * from every tab. Used by the search bar in the menu.
     */
    public static List<Feature> search(String query) {
        List<Feature> out = new ArrayList<>();
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        for (Feature f : FEATURES) {
            if (hidden(f)) continue;
            StringBuilder hay = new StringBuilder();
            hay.append(f.name()).append(' ').append(f.description()).append(' ').append(f.category().displayName());
            if (f.subcategory() != null) hay.append(' ').append(f.subcategory());
            for (Setting<?> s : f.settings()) hay.append(' ').append(s.name());
            String h = hay.toString().toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String w : words) if (!w.isEmpty() && !h.contains(w)) { all = false; break; }
            if (all) out.add(f);
        }
        return out;
    }

    /** True if a setting's name contains every word of the query (so the search can open that feature's settings). */
    public static boolean settingMatches(Setting<?> s, String query) {
        String h = s.name().toLowerCase(Locale.ROOT);
        for (String w : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) if (!w.isEmpty() && !h.contains(w)) return false;
        return true;
    }
}
