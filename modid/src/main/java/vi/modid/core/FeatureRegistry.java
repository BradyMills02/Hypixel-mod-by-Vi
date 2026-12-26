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
        if (category == Category.DEV) return List.copyOf(DevCard.all(new String[0]));
        List<Feature> out = new ArrayList<>();
        for (Feature f : FEATURES) {
            if (f.category() != category) continue;
            if (sub != null && !sub.equals(f.subcategory())) continue;
            if (hidden(f)) continue;
            out.add(f);
        }
        return out;
    }

    /** True for a feature that is only debug settings, and for unfinished placeholders if the user hides those. */
    private static boolean hidden(Feature f) {
        if (f.isSettingsOnly() && !f.settings().isEmpty() && f.menuSettings().isEmpty()) return true; // all on the Dev tab
        return f.description().startsWith("(placeholder)")
                && Features.MISC_SETTINGS != null && Features.MISC_SETTINGS.hideBrokenFeatures.get();
    }

    /**
     * Features whose name, description, tab or any setting name contains every word of the query (case ignored),
     * from every tab, then the matching debug settings. Used by the search bar in the menu.
     */
    public static List<Feature> search(String query) {
        List<Feature> out = new ArrayList<>();
        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        for (Feature f : FEATURES) {
            if (hidden(f)) continue;
            StringBuilder hay = new StringBuilder();
            hay.append(f.name()).append(' ').append(f.description()).append(' ').append(f.category().displayName());
            if (f.subcategory() != null) hay.append(' ').append(f.subcategory());
            for (Setting<?> s : f.menuSettings()) hay.append(' ').append(s.name());
            if (containsAll(hay.toString(), words)) out.add(f);
        }
        out.addAll(DevCard.all(words));
        return out;
    }

    /** True if a setting's name contains every word of the query (so the search can open that feature's settings). */
    public static boolean settingMatches(Setting<?> s, String query) {
        return containsAll(s.name(), query.toLowerCase(Locale.ROOT).trim().split("\\s+"));
    }

    /** {@code words} must be lower case. */
    static boolean containsAll(String text, String[] words) {
        String h = text.toLowerCase(Locale.ROOT);
        for (String w : words) if (!h.contains(w)) return false;
        return true;
    }
}
