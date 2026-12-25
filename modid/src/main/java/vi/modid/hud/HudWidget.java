package vi.modid.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import vi.modid.core.Setting;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * One draggable on-screen element. Its position (percent of free screen space) and scale
 * live in Settings owned by the feature that registered it, so they save with the config.
 */
public final class HudWidget {
    /** What a widget draws this frame: its size (unscaled) and a draw call that paints at (0,0). */
    public interface Content {
        int width();
        int height();
        void draw(GuiGraphicsExtractor g);
        /** A click at (x, y) inside the widget, in unscaled widget pixels. Return true if it did something. */
        default boolean click(double x, double y, int button) { return false; }
    }

    /** Where a panel can show up. Edit HUD uses it to filter and sort the panels it shows. */
    public enum Where {
        ANYWHERE("Anywhere"),
        HUB("Hub", "hub"),
        MINING("Mines", "gold mine", "deep caverns", "dwarven mines", "crystal hollows", "mineshaft", "glacite"),
        FORAGING("Galatea & Park", "galatea", "moonglade marsh", "torrhus canyon", "the park"),
        CRIMSON_ISLE("Crimson Isle", "crimson isle"),
        GARDEN("Garden", "garden"),
        PRIVATE_ISLAND("Private Island", "private island"),
        RIFT("Rift", "rift"),
        DUNGEONS("Dungeons", "catacombs", "dungeon hub"),
        SLAYER("Slayer areas", "hub", "spider's den", "the end", "the park", "crimson isle");

        public final String label;
        private final String[] islands; // lower-case tab-list island names (or parts of them)

        Where(String label, String... islands) { this.label = label; this.islands = islands; }

        /** True if this place covers the island the tab list shows ("" = not known). */
        public boolean covers(String island) {
            if (this == ANYWHERE) return true;
            String i = island.toLowerCase(java.util.Locale.ROOT);
            if (i.isEmpty()) return false;
            for (String n : islands) if (n.equals("hub") ? i.equals("hub") : i.contains(n)) return true;
            return false;
        }
    }

    /** When a panel shows up. Edit HUD uses it to filter panels and to label them. */
    public enum When {
        ALWAYS("Always"),
        FISHING("While fishing"),
        MINING("While mining"),
        FORAGING("While foraging"),
        HUNTING("While hunting"),
        DIANA("Diana event"),
        SLAYER("Slayer quests"),
        DUNGEON("In dungeons"),
        POPUP("Pop-ups");

        public final String label;
        When(String label) { this.label = label; }
    }

    public final String name;
    public final Setting.Slider x, y, scale;
    private Where[] where = {Where.ANYWHERE};
    private When when = When.ALWAYS;

    /** Tags where this panel can show up (for Edit HUD's filter). Default: Anywhere. */
    public HudWidget where(Where... places) { if (places.length > 0) this.where = places; return this; }

    /** Tags when this panel shows up (for Edit HUD's filter). Default: Always. */
    public HudWidget when(When w) { this.when = w; return this; }

    public Where[] places() { return where; }
    public When timing() { return when; }
    public boolean isInteractive() { return interactive; }

    /** True if the panel can show in this place (panels tagged Anywhere show in every place). */
    public boolean showsIn(Where place) {
        for (Where w : where) if (w == place || w == Where.ANYWHERE) return true;
        return false;
    }

    /** True if the panel can show on this island (tab-list name). */
    public boolean showsOn(String island) {
        for (Where w : where) if (w.covers(island)) return true;
        return false;
    }
    final BooleanSupplier active;
    final Function<Boolean, Content> content; // argument: true when shown in the HUD editor (use sample data)
    private final double defX, defY, defScale;

    // last drawn screen-space bounds, used by the editor for hit-testing
    int bx, by, bw, bh;
    float drawScale = 1;
    Content lastContent;
    boolean interactive, alert;

    /** Makes this widget a pop-up: it always fits on the screen, and is drawn on top of an open inventory or chest. */
    public HudWidget alert() { this.alert = true; return this; }

    /** Draw this widget on top of inventories/chests too, and let clicks reach it (e.g. a Session / Total switch). */
    public HudWidget interactive() { this.interactive = true; return this; }

    public HudWidget(String name, Setting.Slider x, Setting.Slider y, Setting.Slider scale,
                     BooleanSupplier active, Function<Boolean, Content> content) {
        this.name = name; this.x = x; this.y = y; this.scale = scale;
        this.active = active; this.content = content;
        this.defX = x.defaultValue(); this.defY = y.defaultValue(); this.defScale = scale.defaultValue();
    }

    public void resetToDefault() { x.set(defX); y.set(defY); scale.set(defScale); }
}
