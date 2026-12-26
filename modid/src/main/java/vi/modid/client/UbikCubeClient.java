package vi.modid.client;

import vi.modid.core.Profiles;
import vi.modid.core.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.rift.UbikCubeFeature;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Ubik's Cube cooldown. A Split or Steal match ends with "You earned X Motes in this match!" (X can be 0 when you
 * were stolen from). That message starts a real-time timer saved per SkyBlock profile in skyhub_rift.json, so it keeps counting
 * while the game is closed. When it runs out we remind you once (chat + sound), optionally again every N minutes.
 */
public final class UbikCubeClient {
    /** Confirmed in the owner's logs (December 2026). The debug toggle logs nearby Rift chat. */
    private static final Pattern MATCH_END = Pattern.compile("^You earned [\\d,]+ Motes? in this match!?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DEBUG_WORDS = Pattern.compile("(?i)ubik|motes in|split|steal|cube|cooldown");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static UbikCubeFeature feature;
    private static Path file;
    /** Epoch ms when the cube is ready again. 0 = no timer known (treated as ready). */
    private static long readyAt;
    /** Epoch ms of the last reminder for the current cooldown; 0 = not reminded yet. */
    private static long remindedAt;
    private static ItemStack icon;

    private UbikCubeClient() {}

    public static void register(UbikCubeFeature f) {
        feature = f;
        Profiles.store(UbikCubeClient::save, UbikCubeClient::load);
        ClientTickEvents.END_CLIENT_TICK.register(UbikCubeClient::tick);
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (!overlay) onChat(Text.strip(message.getString()));
        });
        HudManager.register(new HudWidget("Ubik's Cube Timer", f.x, f.y, f.scale, UbikCubeClient::hudVisible, UbikCubeClient::panel)
                .where(HudWidget.Where.RIFT).when(HudWidget.When.ALWAYS));
    }

    private static boolean inRift() {
        return SkyBlockLocation.island().toLowerCase(Locale.ROOT).contains("rift");
    }

    private static boolean hudVisible() {
        if (feature == null || !feature.isEnabled()) return false;
        return switch (feature.showHud.get()) {
            case "Never" -> false;
            case "Only In The Rift" -> inRift();
            default -> true;
        };
    }

    static void onChat(String line) {
        if (feature == null || !feature.isEnabled() || line.isEmpty()) return;
        boolean match = MATCH_END.matcher(line).matches();
        if (feature.debug.get() && (match || (inRift() && DEBUG_WORDS.matcher(line).find())))
            SkyHubClient.LOGGER.info("[ubik cube] chat: '{}' -> {}", line, match ? "match end, timer started" : "ignored");
        if (match) start(System.currentTimeMillis());
    }

    /** Called by the "I Just Used It" button. */
    public static void startNow() {
        start(System.currentTimeMillis());
        Chat.say("Ubik's Cube timer started.");
    }

    /** Called by the "Mark Cube As Ready" button. */
    public static void clear() {
        readyAt = 0;
        remindedAt = 0;
        save();
        Chat.say("Ubik's Cube marked as ready.");
    }

    private static void start(long now) {
        readyAt = now + (long) (feature.cooldownMin.get() * 60_000L);
        remindedAt = 0;
        save();
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null || readyAt == 0) return;
        long now = System.currentTimeMillis();
        if (now < readyAt) return;
        if (feature.onlyInRift.get() && !inRift()) return;
        long repeatMs = (long) (feature.repeatMin.get() * 60_000L);
        boolean due = remindedAt == 0 || (repeatMs > 0 && now - remindedAt >= repeatMs);
        if (!due) return;
        remindedAt = now;
        save();
        if (feature.remindChat.get()) Chat.say("§aYour Ubik's Cube is ready! §7Play Split or Steal again.");
        if (feature.remindSound.get()) {
            try {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f,
                        (float) (double) feature.volume.get()));
            } catch (RuntimeException ignored) {}
        }
    }

    private static String format(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format(Locale.ROOT, "%dh %02dm %02ds", h, m, sec);
        return String.format(Locale.ROOT, "%dm %02ds", m, sec);
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CLOCK);
        Panel p = new Panel("Ubik's Cube", PURPLE, icon);
        long left = preview ? 4_980_000L : readyAt - System.currentTimeMillis();
        if (left > 0) {
            p.line("Ready in", LABEL, "", WHITE, format(left), GOLD);
        } else {
            p.line("Status", LABEL, "", WHITE, "READY", GREEN);
        }
        return p.build();
    }

    private static void load() {
        file = Profiles.file("skyhub_rift.json");
        readyAt = remindedAt = 0;
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file)) {
            JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
            if (o.has("ubik_ready_at")) readyAt = o.get("ubik_ready_at").getAsLong();
            if (o.has("ubik_reminded_at")) remindedAt = o.get("ubik_reminded_at").getAsLong();
        } catch (Exception e) {
            SkyHubClient.LOGGER.warn("Could not read {}", file, e);
            SafeFiles.backUp(file, SkyHubClient.LOGGER);
        }
    }

    private static void save() {
        if (file == null) return;
        JsonObject o = new JsonObject();
        o.addProperty("ubik_ready_at", readyAt);
        o.addProperty("ubik_reminded_at", remindedAt);
        try {
            SafeFiles.write(file, GSON.toJson(o));
        } catch (Exception e) {
            SkyHubClient.LOGGER.warn("Could not save {}", file, e);
        }
    }
}
