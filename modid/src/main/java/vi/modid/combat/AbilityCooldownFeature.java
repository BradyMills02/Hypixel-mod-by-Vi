package vi.modid.combat;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Ability Cooldowns: a timer for every item ability you use (cooldown read from the item's lore), a reminder when it is
 * ready again, a countdown drawn on the hotbar slot of each item whose ability is cooling down, and hints for good moments to use one (low health with a heal ready, your slayer boss just spawned).
 * Display and sound only: it never uses an ability for you.
 */
public class AbilityCooldownFeature extends Feature {
    public final Setting.Bool readyAlert = add(new Setting.Bool("ready_alert", "On-Screen Alert When Ready", true));
    public final Setting.Bool readySound = add(new Setting.Bool("ready_sound", "Ding When Ready", true));
    public final Setting.Bool readyChat = add(new Setting.Bool("ready_chat", "Chat Line When Ready", false));
    public final Setting.Slider minCooldown = add(new Setting.Slider("min_cooldown", "Only Remind For Cooldowns Of At Least (s)", 3, 0, 60, 1));
    public final Setting.Bool panel = add(new Setting.Bool("panel", "Cooldown Panel", true));
    public final Setting.Bool hotbar = add(new Setting.Bool("hotbar", "Countdown On Hotbar Slots", true));
    public final Setting.Bool hotbarShade = add(new Setting.Bool("hotbar_shade", "Darken Hotbar Slot While On Cooldown", true));
    public final Setting.Bool classAbilities = add(new Setting.Bool("class_abilities", "Dungeon Class Ability Ready Alert", true));

    public final Setting.Group hints = add(new Setting.Group("hints", "Best Time To Use Hints"));
    public final Setting.Bool healHint = inHints(new Setting.Bool("heal_hint", "Low Health: Remind To Use A Heal", true));
    public final Setting.Slider healAt = inHints(new Setting.Slider("heal_at", "Low Health Means Below (%)", 40, 10, 90, 5));
    public final Setting.Bool bossHint = inHints(new Setting.Bool("boss_hint", "Slayer Boss Spawned: Remind Big Abilities", true));
    public final Setting.Slider bigCooldown = inHints(new Setting.Slider("big_cooldown", "Big Ability = Cooldown Of At Least (s)", 20, 5, 120, 5));

    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 80, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Ability Lore, Action Bar & Chat Lines (debug)", false));

    public AbilityCooldownFeature() {
        super("ability_cooldowns", "Ability Cooldowns",
                "Timers for your item abilities, a reminder when each is ready again, and hints for the best time to use one.",
                Category.COMBAT);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
    private <S extends Setting<?>> S inHints(S s) { s.setGroup(hints); return add(s); }
}
