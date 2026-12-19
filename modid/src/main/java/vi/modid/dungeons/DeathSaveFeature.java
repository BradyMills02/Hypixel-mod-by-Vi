package vi.modid.dungeons;

import vi.modid.core.Setting;

/** Cooldowns of things that save you from death: Bonzo's Mask, Spirit Mask, Phoenix pet. */
public class DeathSaveFeature extends DungeonFeature {
    public final Setting.Bool readyAlert = add(new Setting.Bool("ready_alert", "Alert When One Is Ready Again", true));
    public final Setting.Bool procAlert = add(new Setting.Bool("proc_alert", "Alert When One Saves You", true));
    public final Setting.Bool everywhere = add(new Setting.Bool("everywhere", "Also Outside Dungeons", true));
    public final Setting.Slider bonzoCd = add(new Setting.Slider("bonzo_cd", "Bonzo's Mask Cooldown (s)", 360, 30, 400, 5));
    public final Setting.Slider bonzoStarCd = add(new Setting.Slider("bonzo_star_cd", "⚚ Bonzo's Mask Cooldown (s)", 180, 30, 400, 5));
    public final Setting.Slider spiritCd = add(new Setting.Slider("spirit_cd", "Spirit Mask Cooldown (s)", 30, 5, 120, 1));
    public final Setting.Slider phoenixCd = add(new Setting.Slider("phoenix_cd", "Phoenix Pet Cooldown (s)", 60, 10, 120, 1));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 45, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public DeathSaveFeature() {
        super("death_save_timers", "Death-Save Timers",
                "Countdown for Bonzo's Mask, Spirit Mask and Phoenix pet after they save you, with an alert when "
                        + "each is ready again. Cooldowns are editable in case Hypixel changes them.", "Run");
    }
}
