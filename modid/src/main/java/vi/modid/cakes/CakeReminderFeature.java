package vi.modid.cakes;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Century Cake Reminder: remembers when you ate each Century Cake (their stats last 48 real hours) and tells you
 * before and when they run out. Display and sound only; it never eats anything for you.
 */
public class CakeReminderFeature extends Feature {
    public static final String LAST_HOURS = "Last 3 Hours", ALWAYS = "Always", NEVER = "Never";

    public final Setting.Slider earlyMin = add(new Setting.Slider("early_min", "Warn Before They Run Out (min, 0 = off)", 30, 0, 180, 5));
    public final Setting.Slider repeatMin = add(new Setting.Slider("repeat_min", "Remind Again Every (min, 0 = once)", 60, 0, 180, 10));
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Alert", true));
    public final Setting.Bool chat = add(new Setting.Bool("chat", "Chat Message", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool holdInRuns = add(new Setting.Bool("hold_in_runs", "Wait Until I Leave Dungeons / Kuudra", true));
    public final Setting.Choice showHud = add(new Setting.Choice("show_hud", "Show Panel",
            List.of(LAST_HOURS, ALWAYS, NEVER), LAST_HOURS));
    public final Setting.Action forget;
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 85, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Century Cakes (debug)", false));

    public CakeReminderFeature(Runnable onForget) {
        super("century_cakes", "Century Cake Reminder",
                "Remembers when you ate your Century Cakes and reminds you when their 48 hours are nearly up or over.",
                Category.ITEMS_PETS);
        forget = add(new Setting.Action("forget", "Forget This Profile's Cakes", "Forget", onForget).askFirst());
        setEnabled(true);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
