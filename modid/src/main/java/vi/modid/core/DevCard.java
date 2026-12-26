package vi.modid.core;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * One card on the Dev tab: the debug switches and test buttons of every feature from one other tab.
 * Only a view. The settings still belong to their own feature and are saved there, so this is never registered.
 */
public final class DevCard extends Feature {
    /** One row, named after the feature it belongs to. */
    public record Row(Feature owner, Setting<?> setting) {
        public String label() { return owner.name() + ": " + setting.name().replace(" (debug)", ""); }
    }

    private final List<Row> rows;

    private DevCard(Category from, List<Row> rows) {
        super("dev_" + from.name().toLowerCase(java.util.Locale.ROOT), from.displayName(), about(rows), Category.DEV);
        this.rows = rows;
        settingsOnly();
        for (Row r : rows) add(r.setting());
    }

    public List<Row> rows() { return rows; }

    /** Says which switches are on, so one left on is easy to find. */
    private static String about(List<Row> rows) {
        String on = rows.stream().filter(r -> r.setting() instanceof Setting.Bool b && b.get())
                .map(r -> r.owner().name()).distinct().collect(Collectors.joining(", "));
        return on.isEmpty() ? "All off." : "On: " + on + ".";
    }

    /** One card per tab, in tab order. With search words, only the rows that contain them all. */
    static List<DevCard> all(String[] words) {
        Map<Category, List<Row>> byTab = new EnumMap<>(Category.class);
        for (Feature f : FeatureRegistry.all()) {
            for (Setting<?> s : f.settings()) {
                if (!s.isDev() || s.hidden()) continue;
                String text = Category.DEV.displayName() + " debug " + f.category().displayName() + " " + f.name() + " " + s.name();
                if (!FeatureRegistry.containsAll(text, words)) continue;
                byTab.computeIfAbsent(f.category(), c -> new ArrayList<>()).add(new Row(f, s));
            }
        }
        List<DevCard> out = new ArrayList<>();
        byTab.forEach((tab, rows) -> out.add(new DevCard(tab, rows)));
        return out;
    }
}
