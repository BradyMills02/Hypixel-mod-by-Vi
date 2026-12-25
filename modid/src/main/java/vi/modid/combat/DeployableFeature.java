package vi.modid.combat;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Deployable Alerts: a small panel for your own power orb, flare, lantern, umberella, black hole or totem, with
 * warnings when it is about to run out, has run out, or you walked out of its range. Display and sound only.
 */
public class DeployableFeature extends Feature {
    public final Setting.Bool panel = add(new Setting.Bool("panel", "Deployable Panel", true));
    public final Setting.Bool soonAlert = add(new Setting.Bool("soon_alert", "Alert: Running Out Soon", true));
    public final Setting.Slider soonSeconds = add(new Setting.Slider("soon_seconds", "Soon Means This Many Seconds Left", 10, 3, 60, 1));
    public final Setting.Bool expiredAlert = add(new Setting.Bool("expired_alert", "Alert: Ran Out", true));
    public final Setting.Bool rangeAlert = add(new Setting.Bool("range_alert", "Alert: Out Of Range", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound With Alerts", true));
    public final Setting.Slider x = add(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = add(new Setting.Slider("y", "Panel Y (%)", 40, 0, 100, 1));
    public final Setting.Slider scale = add(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Deployable Lines (debug)", false));

    public DeployableFeature() {
        super("deployable_alerts", "Deployable Alerts",
                "Time left on your own power orb, flare, lantern or totem, with warnings when it runs out or you walk away.",
                Category.COMBAT);
    }
}
