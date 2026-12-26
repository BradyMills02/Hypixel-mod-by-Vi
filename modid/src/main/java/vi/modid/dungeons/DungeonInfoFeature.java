package vi.modid.dungeons;

import vi.modid.core.Setting;

import java.util.List;

/** Run Info panel: secrets, crypts, deaths, puzzles, cleared %, blessings and an estimated score. */
public class DungeonInfoFeature extends DungeonFeature {
    public final Setting.Bool score = add(new Setting.Bool("score", "Show Estimated Score (beta)", true));
    public final Setting.Bool scoreAlert = add(new Setting.Bool("score_alert", "Alert When Estimated Score Reaches 300 (S+)", true));
    public final Setting.Choice paul = add(new Setting.Choice("paul", "Paul's EZPZ Perk (+10 score)",
            List.of("Off", "On"), "Off"));
    /** The mayor term (election year) "On" was chosen in, 0 when off. Not shown in the menu. */
    public final Setting.Slider paulTerm = add(new Setting.Slider("paul_term", "Paul Term", 0, 0, 1_000_000, 1));
    public final Setting.Bool blessingsShown = add(new Setting.Bool("blessings", "Show Blessings Found (beta)", true));
    public final Setting.Bool party = add(new Setting.Bool("party", "Show Party Classes", true));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 55, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public DungeonInfoFeature() {
        super("dungeon_info", "Run Info Panel",
                "Secrets found vs needed, crypts (x/5), deaths, puzzles, cleared %, party classes, blessings and an "
                        + "estimated score with an S+ alert. Reads the tab list and sidebar.", "Run");
        paulTerm.hide();
    }
}
