package vi.modid.core;

import java.util.ArrayList;
import java.util.List;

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
            out.add(f);
        }
        return out;
    }
}
