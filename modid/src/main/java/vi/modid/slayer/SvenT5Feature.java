package vi.modid.slayer;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Combat > Slayers > Sven T5 Helper: finds the Alpha Chief you are supposed to hit in the
 * Tier V Sven Packmaster (Packmaster Soul) fight and outlines it.
 *
 * Phase 1: the chief the boss is floating towards (named on the panel only, not outlined).
 * Phase 2: the chief Sven possessed, from its tells (Ranger jumps, Explosive teleports,
 *          Warrior runs ~1.5x faster, orange blocks / glued-to-you = Howling). Sven gets forced out
 *          and possesses a new chief several times, so each possession is worked out again, and the
 *          most recent strong tell always wins. Only two things are ever outlined: Sven while it is out,
 *          and the chief it is inside while it is in.
 * Phase 3: reminds you which attack pattern Sven copied.
 */
public class SvenT5Feature extends Feature {
    public final Setting.Bool onlyMine = add(new Setting.Bool("only_mine", "Only Track My Own Boss (ignore other players')", true));
    public final Setting.Bool showBoss = add(new Setting.Bool("show_boss", "Highlight Sven When It's Out", true));
    public final Setting.Bool phase1 = add(new Setting.Bool("phase1", "Phase 1: Name Pup Sven Floats Towards (panel)", true));
    public final Setting.Bool phase2 = add(new Setting.Bool("phase2", "Phase 2: Find Possessed Chief", true));
    public final Setting.Bool showLikely = add(new Setting.Bool("show_likely", "Show Best Guess Before Confirmed", true));
    public final Setting.Bool tracer = add(new Setting.Bool("tracer", "Line From You To Target", true));
    public final Setting.Bool alert = add(new Setting.Bool("alert", "Chat + Sound When Confirmed", true));
    public final Setting.Bool hud = add(new Setting.Bool("hud", "Show Sven T5 Panel", true));

    public final Setting.Group tuning = add(new Setting.Group("tuning", "Detection Tuning"));
    public final Setting.Slider teleportDist = inTuning(new Setting.Slider("tp_dist", "Teleport = moved more than (blocks in 4 ticks)", 4.0, 2.0, 10.0, 0.5));
    public final Setting.Slider jumpHeight = inTuning(new Setting.Slider("jump_h", "Jump = rose more than (blocks)", 1.0, 0.6, 3.0, 0.1));
    /** Learned automatically from fights where Warrior wasn't the possessed one. 0 = not learned yet. */
    public final Setting.Slider warriorNormal = inTuning(new Setting.Slider("warrior_normal", "Normal Warrior Speed (b/s, auto-learned)", 0, 0, 20, 0.1));
    public final Setting.Slider warriorFactor = inTuning(new Setting.Slider("warrior_factor", "Possessed Warrior = this x faster", 1.3, 1.1, 2.0, 0.05));
    public final Setting.Slider gluedTime = inTuning(new Setting.Slider("glued_s", "Howling Glued To You For (s)", 2.5, 1, 6, 0.5));

    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider hudX = inLayout(new Setting.Slider("hud_x", "Panel X (%)", 50, 0, 100, 1));
    public final Setting.Slider hudY = inLayout(new Setting.Slider("hud_y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider hudScale = inLayout(new Setting.Slider("hud_scale", "Panel Size", 1.2, 0.5, 3.0, 0.1));

    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Boss / Chief Data (debug)", false));

    public SvenT5Feature() {
        super("sven_t5", "Sven T5 Helper",
                "Outlines the Alpha Chief you should hit in the Tier V Sven (Packmaster Soul) fight.",
                Category.COMBAT, "Slayers");
        setEnabled(true);
    }

    private <S extends vi.modid.core.Setting<?>> S inTuning(S s) { add(s); s.setGroup(tuning); return s; }
    private <S extends vi.modid.core.Setting<?>> S inLayout(S s) { add(s); s.setGroup(layout); return s; }
}
