package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import vi.modid.alerts.Alerts;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.skyblock.Text;

/**
 * Worms and Scathas: tells you which of the two you got as soon as its name tag is in sight, and when the next one can
 * spawn. It starts at Hypixel's own "You hear the sound of something approaching..." line.
 */
public class WormAlertFeature extends Feature implements CrystalHollowsState.Listener {
    private static final int SCATHA = 0xFFFF5555, WORM = 0xFFFFFFFF, READY = 0xFF55FF55;
    private static final long LOOK_MS = 10_000, COOLDOWN_MS = 30_000;
    private static final double RANGE = 40;

    public final Setting.Bool which = add(new Setting.Bool("which", "Alert: Worm Or Scatha", true));
    public final Setting.Bool ready = add(new Setting.Bool("ready", "Alert When The Next One Can Spawn", true));
    public final Setting.Bool timer = add(new Setting.Bool("timer", "Show The Cooldown", true));
    public final Setting.Bool pet = add(new Setting.Bool("pet", "Alert On A Scatha Pet", true));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Play A Sound", true));
    public final Setting.Slider x = add(new Setting.Slider("x", "Cooldown X (%)", 50, 0, 100, 1));
    public final Setting.Slider y = add(new Setting.Slider("y", "Cooldown Y (%)", 74, 0, 100, 1));
    public final Setting.Slider scale = add(new Setting.Slider("scale", "Cooldown Size", 1.0, 0.5, 3.0, 0.1));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Worms (debug)", false));

    private final CrystalHollowsState state;
    private long spawnedAt;
    private boolean looking, cooling;
    private int ticks;

    public WormAlertFeature(CrystalHollowsState state) {
        super("worm_alert", "Worm & Scatha Alert",
                "Says whether a Worm or a Scatha spawned, and when the 30 second cooldown is over.", Category.MINING);
        this.state = state;
        state.addListener(this);
        setEnabled(true);
    }

    void onChatLine(String text) {
        if (!isEnabled() || !state.inCrystalHollows()) return;
        if (HollowsText.wormSpawns(text)) {
            spawnedAt = System.currentTimeMillis();
            looking = cooling = true;
            if (debug.get()) SkyHubClient.LOGGER.info("[worm] '{}'", text);
        } else if (text.startsWith("PET DROP!") && text.contains("Scatha") && pet.get()) {
            Alerts.show("Scatha pet!", 0xFFFFAA00, sound.get());
        }
    }

    void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null || !isEnabled() || !state.inCrystalHollows()) { looking = cooling = false; return; }
        long since = System.currentTimeMillis() - spawnedAt;
        if (cooling && since >= COOLDOWN_MS) {
            cooling = false;
            if (ready.get()) Alerts.show("Worms can spawn again", READY, sound.get());
        }
        if (since > LOOK_MS) looking = false;
        if (!looking || ++ticks % 2 != 0) return;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getCustomName() == null || e.distanceTo(mc.player) > RANGE) continue;
            String tag = Text.strip(e.getCustomName().getString()), found = HollowsText.worm(tag);
            if (found == null || !HollowsClient.newSince(e, since)) continue;
            looking = false;
            if (debug.get()) SkyHubClient.LOGGER.info("[worm] tag '{}' is a {}", tag, found);
            boolean scatha = found.equals("Scatha");
            if (which.get()) Alerts.show(scatha ? "SCATHA!" : "Worm", scatha ? SCATHA : WORM, sound.get());
            return;
        }
    }

    /** "Worm cooldown: 12s", or null. */
    String hint() {
        if (!isEnabled() || !timer.get() || !cooling) return null;
        return "Worm cooldown: " + Math.max(1, (COOLDOWN_MS - (System.currentTimeMillis() - spawnedAt) + 999) / 1000) + "s";
    }

    @Override public void onLobbyChange() { looking = cooling = false; }
}
