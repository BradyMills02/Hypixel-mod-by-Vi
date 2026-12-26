package vi.modid.client.gui;

import vi.modid.core.Category;
import vi.modid.core.Feature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Order and section headings of the feature cards. Finished features first, placeholders last. */
final class MenuLayout {
    record Section(String title, List<Feature> features) {}

    private static final String NOT_BUILT = "Not built yet";

    /** Section titles in the order they are shown. Tabs with subcategories use those names. */
    private static final List<String> ORDER = List.of(
            "Mod", "Alerts",
            "Pests", "Garden", "Greenhouse",
            "Tracking", "Alerts and timers",
            "Profit and info", "Glacite", "Crystal Hollows",
            "General", "Slayers", "Kuudra",
            "Run", "Party", "Boss", "Loot",
            "Minions", "Diana", "Chocolate Factory", "Calendar", "Chat", "Waypoints",
            "Prices", "Drops and items",
            "Reminders", "Routes", "Other");

    /** For tabs without subcategories: feature id to section title. */
    private static final Map<String, String> SECTIONS = Map.ofEntries(
            Map.entry("mod_settings", "Mod"), Map.entry("other_mods", "Mod"), Map.entry("alerts", "Alerts"),
            Map.entry("pest_alert", "Pests"), Map.entry("pest_swap", "Pests"),
            Map.entry("garden_visitors", "Garden"), Map.entry("crop_fever", "Garden"),
            Map.entry("greenhouse_planner", "Greenhouse"), Map.entry("greenhouse_panel", "Greenhouse"),
            Map.entry("fishing_tracker", "Tracking"), Map.entry("trophy_checklist", "Tracking"),
            Map.entry("hook_timer", "Alerts and timers"), Map.entry("sea_creature_alert", "Alerts and timers"),
            Map.entry("bait_warning", "Alerts and timers"),
            Map.entry("mining_profit", "Profit and info"), Map.entry("mining_info", "Profit and info"),
            Map.entry("glacite", "Glacite"), Map.entry("glacite_tunnels", "Glacite"),
            Map.entry("jungle_cheese", "Crystal Hollows"), Map.entry("crystal_path", "Crystal Hollows"),
            Map.entry("hollows_map", "Crystal Hollows"), Map.entry("wishing_compass", "Crystal Hollows"),
            Map.entry("metal_detector", "Crystal Hollows"), Map.entry("powder_chests", "Crystal Hollows"),
            Map.entry("chest_loot", "Crystal Hollows"), Map.entry("nucleus_profit", "Crystal Hollows"),
            Map.entry("worm_alert", "Crystal Hollows"), Map.entry("golden_goblin", "Crystal Hollows"),
            Map.entry("hollows_walls", "Crystal Hollows"),
            Map.entry("mining_routes", "Routes"), Map.entry("foraging_routes", "Routes"),
            Map.entry("foraging_tracker", "Tracking"), Map.entry("foraging_beacon", "Reminders"), Map.entry("century_cakes", "Reminders"),
            Map.entry("price_tooltip", "Prices"), Map.entry("bazaar_alerts", "Prices"),
            Map.entry("pet_display", "Drops and items"), Map.entry("pet_wheel", "Drops and items"), Map.entry("sack_log", "Drops and items"),
            Map.entry("rare_drop_animation", "Drops and items"));

    private MenuLayout() {}

    /** category is null for search results, which only get the placeholders moved to the end. */
    static List<Section> sections(List<Feature> features, Category category) {
        List<Feature> sorted = new ArrayList<>(features);
        // stable sort: inside a section the registration order is kept
        sorted.sort(Comparator.comparingInt(f -> category == null ? (placeholder(f) ? 1 : 0) : rank(title(f))));
        List<Section> out = new ArrayList<>();
        String last = null;
        for (Feature f : sorted) {
            String t = category == null ? "" : title(f);
            if (!t.equals(last)) {
                out.add(new Section(t, new ArrayList<>()));
                last = t;
            }
            out.get(out.size() - 1).features().add(f);
        }
        // a lone heading says nothing the tab title does not
        if (out.size() == 1 && !out.get(0).title().equals(NOT_BUILT)) {
            return List.of(new Section("", out.get(0).features()));
        }
        return out;
    }

    private static boolean placeholder(Feature f) { return f.description().startsWith("(placeholder)"); }

    private static String title(Feature f) {
        if (placeholder(f)) return NOT_BUILT;
        if (f.subcategory() != null) return f.subcategory();
        String fallback = f.category().subcategories().isEmpty() ? "Other" : "General";
        return SECTIONS.getOrDefault(f.id(), fallback);
    }

    private static int rank(String title) {
        if (title.equals(NOT_BUILT)) return ORDER.size() + 1;
        int i = ORDER.indexOf(title);
        return i < 0 ? ORDER.size() : i;
    }
}
