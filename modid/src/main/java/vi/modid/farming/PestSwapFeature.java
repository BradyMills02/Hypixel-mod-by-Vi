package vi.modid.farming;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

import java.util.List;

/**
 * Tells you when to swap loadouts while pest farming: to your pest-chance pet (and Pesthunter equipment) just before
 * the pest cooldown ends, to your pest-killing pet when pests spawn, and back to your farming pet once they're dead.
 * Display and sound only: you do every swap yourself.
 */
public class PestSwapFeature extends Feature {
    private static final List<String> FARM_PETS = List.of("Mooshroom Cow", "Rose Dragon", "Elephant", "Farming pet");
    private static final List<String> CHANCE_PETS = List.of("Mosquito", "Slug", "Pest chance pet");
    private static final List<String> KILL_PETS = List.of("Hedgehog", "Mosquito", "Pest killing pet");

    public final Setting.Slider lead = add(new Setting.Slider("lead", "Warn This Long Before Cooldown Ends (s)", 10, 0, 60, 1));
    public final Setting.Choice farmPet = add(new Setting.Choice("farm_pet", "Farming Pet", FARM_PETS, "Mooshroom Cow"));
    public final Setting.Choice chancePet = add(new Setting.Choice("chance_pet", "Pest Chance Pet", CHANCE_PETS, "Mosquito"));
    public final Setting.Choice killPet = add(new Setting.Choice("kill_pet", "Pest Killing Pet", KILL_PETS, "Hedgehog"));
    public final Setting.Bool equipment = add(new Setting.Bool("equipment", "I Swap Equipment Too (Pesthunter/Blossom)", true));
    public final Setting.Bool screen = add(new Setting.Bool("screen", "Big On-Screen Popup", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Sound", true));
    public final Setting.Bool hud = add(new Setting.Bool("hud", "Show Pest Cooldown Panel", true));
    public final Setting.Slider fallbackCooldown = add(new Setting.Slider("fallback_cd",
            "Your Pest Cooldown If Tab List Hides It (s)", 300, 60, 300, 5));
    public final Setting.Slider fallbackKill = add(new Setting.Slider("fallback_kill",
            "Swap Back After This Long If Pest Count Is Hidden (s)", 45, 10, 120, 5));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Pest Tab Lines (debug)", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 2, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 45, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 2.0, 0.1));

    public PestSwapFeature() {
        super("pest_swap", "Pest Loadout Swap",
                "Popup telling you when to swap pets/equipment for pest farming: pest chance before the cooldown ends, "
                        + "pest killing when they spawn, farming once they're dead. Reads the tab list Pests widget.",
                Category.FARMING);
    }

    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
