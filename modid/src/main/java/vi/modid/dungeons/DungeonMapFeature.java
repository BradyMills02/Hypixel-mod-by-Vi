package vi.modid.dungeons;

import vi.modid.core.Setting;

import java.util.List;

/** Dungeon Map: the rooms the vanilla map shows, outlined in the colour of the class that should clear them, plus an S+ planner. */
public class DungeonMapFeature extends DungeonFeature {
    public final Setting.Bool splits = add(new Setting.Bool("splits", "Outline Rooms by Who Should Clear Them", true));
    public final Setting.Choice puzzles = add(new Setting.Choice("puzzles", "Puzzles Go To",
            List.of("Healer & Tank", "Everyone (split like rooms)"), "Healer & Tank"));
    public final Setting.Choice label = add(new Setting.Choice("label", "Room Label",
            List.of("Player Name", "Class Letter", "Off"), "Player Name"));
    public final Setting.Bool secrets = add(new Setting.Bool("secrets", "Show Secrets Found per Room (found/total)", true));
    public final Setting.Bool players = add(new Setting.Bool("players", "Show Party Positions", true));
    public final Setting.Bool planner = add(new Setting.Bool("planner", "S+ Planner (rooms needed, rooms you can skip)", true));
    public final Setting.Bool assumeSecrets = add(new Setting.Bool("assume_secrets",
            "S+ Planner: Assume Secrets Will Reach the Needed %", true));
    public final Setting.Bool hideInBoss = add(new Setting.Bool("hide_boss", "Hide in the Boss Room", true));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 0, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public DungeonMapFeature() {
        super("dungeon_map", "Dungeon Map (beta)",
                "Redraws the rooms your dungeon map item shows and outlines each in the colour of the class that should "
                        + "clear it: clearers (Archer, Berserk, Mage) each get one side, Healer and Tank get the puzzles, "
                        + "the Mage gets Blood. Updates as more rooms open. The S+ planner says how many more rooms you "
                        + "need for 300 and, once every room is visible, stripes the ones you can skip. "
                        + "Rooms you have stood in show secrets found/total (from the action bar). Rooms come only from "
                        + "the map item.", "Map");
    }
}
