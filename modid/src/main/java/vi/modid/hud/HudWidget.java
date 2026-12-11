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

    public final String name;
    public final Setting.Slider x, y, scale;
    final BooleanSupplier active;
    final Function<Boolean, Content> content; // argument: true when shown in the HUD editor (use sample data)
    private final double defX, defY, defScale;

    // last drawn screen-space bounds, used by the editor for hit-testing
    int bx, by, bw, bh;
    float drawScale = 1;
    Content lastContent;
    boolean interactive;

    /** Draw this widget on top of inventories/chests too, and let clicks reach it (e.g. a Session / Total switch). */
    public HudWidget interactive() { this.interactive = true; return this; }

    public HudWidget(String name, Setting.Slider x, Setting.Slider y, Setting.Slider scale,
                     BooleanSupplier active, Function<Boolean, Content> content) {
        this.name = name; this.x = x; this.y = y; this.scale = scale;
        this.active = active; this.content = content;
        this.defX = x.get(); this.defY = y.get(); this.defScale = scale.get();
    }

    public void resetToDefault() { x.set(defX); y.set(defY); scale.set(defScale); }
}
