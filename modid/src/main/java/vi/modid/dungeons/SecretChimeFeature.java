package vi.modid.dungeons;

import vi.modid.core.Setting;

/** A sound when a dungeon secret is collected in the room you are standing in. Sound only. */
public class SecretChimeFeature extends DungeonFeature {
    public final Setting.Slider volume = add(new Setting.Slider("volume", "Chime Volume", 1.0, 0.1, 1.0, 0.1));

    public SecretChimeFeature() {
        super("secret_chime", "Secret Chime",
                "Plays a sound when the secrets count on the action bar goes up for the room you are standing in. "
                        + "A teammate's secret in the same room chimes too.", "Run");
    }
}
