package vi.modid.tracker;

import vi.modid.core.ConfigManager;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.Panel;

import java.util.List;

/** What the tracker panels share: the view setting, the grey view word, Reset Session and the idle slider. */
public final class TrackerUi {
    private TrackerUi() {}

    /** The saved view of a panel, changed by clicking the grey word under it (so it isn't listed in the menu). */
    public static Setting.Choice view(String id, String def) {
        Setting.Choice c = new Setting.Choice(id, "Panel Shows", List.of(Views.SESSION, Views.DAILY, Views.TOTAL), def);
        c.hide();
        return c;
    }

    /**
     * The Diana panels: Event (the current mayor term, "Mayor Term" in older versions), Total or Session.
     * They had Daily before; a panel left on that shows Event now.
     */
    public static Setting.Choice eventView(String id) {
        Setting.Choice c = new Setting.Choice(id, "Panel Shows", List.of(Views.EVENT, Views.TOTAL, Views.SESSION), Views.EVENT)
                .alias("Mayor Term", Views.EVENT).alias(Views.DAILY, Views.EVENT);
        c.hide();
        return c;
    }

    public static Setting.Slider idleSlider() {
        return new Setting.Slider("afk_after", "Pause When Idle (min)", 1, 0, 30, 1);
    }

    public static long ms(Setting.Slider minutes) { return Math.round(minutes.get()) * 60_000L; }

    /** The grey view word, and with an inventory open on Session a red Reset Session line. reset may be null. */
    public static Panel footer(Panel p, Setting.Choice view, ResetArm arm, Runnable reset) {
        p.link(view.get(), Panel.GRAY, () -> {
            view.cycle();
            if (arm != null) arm.clear();
            ConfigManager.save();
        });
        if (reset != null && HudManager.interactiveFrame() && view.get().equals(Views.SESSION)) {
            p.link(arm.armed(System.currentTimeMillis()) ? "Confirm Reset" : "Reset Session", Panel.RED, () -> {
                if (arm.click(System.currentTimeMillis())) reset.run();
            });
        }
        return p;
    }
}
