package vi.modid.misc;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Time left on your Booster Cookie and God Potion, with a warning. */
public class BuffTimersFeature extends Feature {
    public final Setting.Bool alert = add(new Setting.Bool("alert", "Warn When Low And When Gone", true));
    public final Setting.Slider cookieHours = add(new Setting.Slider("cookie_hours", "Cookie Is Low Under (hours)", 24, 1, 96, 1));
    public final Setting.Slider godMinutes = add(new Setting.Slider("god_minutes", "God Potion Is Low Under (minutes)", 60, 5, 360, 5));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 32, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Cookie And God Potion Lines (debug)", false));

    public BuffTimersFeature() {
        super("buff_timers", "Cookie & God Potion Timers",
                "Shows the time left on your Booster Cookie and God Potion, from the text under the tab list. Opening the "
                        + "SkyBlock Menu or /effects also updates it. The God Potion stops counting on private islands, "
                        + "in dungeons and while you are offline.",
                Category.ITEMS_PETS);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
