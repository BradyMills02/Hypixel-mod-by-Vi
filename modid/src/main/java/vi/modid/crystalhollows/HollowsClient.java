package vi.modid.crystalhollows;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import vi.modid.core.Features;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.ChatFeed;

import java.nio.file.Path;
import java.util.regex.Pattern;

/** Connects the Crystal Hollows tools (compass, map, metal detector, chests, trackers, worms, goblins) to the game. */
public final class HollowsClient {
    private static final Pattern COLOR = Pattern.compile("§.");
    /** Labels are pulled in to at most this far away, so far places can still be read. */
    private static final double LABEL_FAR = 24;

    private HollowsClient() {}

    public static void register(Path configDir) {
        Features.WISHING_COMPASS.install();
        Features.HOLLOWS_MAP.install();
        Features.CHEST_LOOT.install(configDir);
        Features.NUCLEUS_PROFIT.install(configDir);

        Features.CH_STATE.addListener(new CrystalHollowsState.Listener() {
            @Override public void onCrystalCollected(String crystal, Vec3 pos) { Features.NUCLEUS_PROFIT.onStep(); }
        });

        MetalDetectorFeature metal = Features.METAL_DETECTOR;
        CrystalHollowsClient.line("Metal Detector", metal.x, metal.y, metal.scale, metal::hint, "Treasure: 14m", 0xFF55FFFF);
        PowderChestFeature chests = Features.POWDER_CHESTS;
        CrystalHollowsClient.line("Chest Timer", chests.x, chests.y, chests.scale, chests::hint, "Chest: 41s left", 0xFF55FF7F);
        WormAlertFeature worms = Features.WORM_ALERT;
        CrystalHollowsClient.line("Worm Cooldown", worms.x, worms.y, worms.scale, worms::hint, "Worm cooldown: 12s", 0xFFFFD54F);

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Features.CH_PLACES.tick(mc);
            Features.WISHING_COMPASS.tick();
            metal.tick(mc);
            chests.tick(mc);
            worms.tick(mc);
            Features.GOLDEN_GOBLIN.tick(mc);
            Features.CHEST_LOOT.tick();
            Features.NUCLEUS_PROFIT.tick();
        });
        ChatFeed.register((message, overlay) -> {
            if (!Features.CH_STATE.inCrystalHollows()) return;
            String all = COLOR.matcher(message.getString()).replaceAll("");
            if (overlay) {
                metal.onActionBar(all);
                return;
            }
            for (String raw : all.split("\n")) { // the reward lists need the spaces in front
                String line = raw.trim();
                Features.CHEST_LOOT.onChatLine(raw);
                Features.NUCLEUS_PROFIT.onChatLine(raw, message);
                Features.CH_PLACES.onChatLine(line);
                Features.WISHING_COMPASS.onChatLine(line);
                metal.onChatLine(line);
                chests.onChatLine(line);
                worms.onChatLine(line);
                Features.GOLDEN_GOBLIN.onChatLine(line);
            }
        });
    }

    /** True if this entity came into the world after something that happened sinceMs ago (or just before it). */
    static boolean newSince(Entity e, long sinceMs) { return e.tickCount * 50L <= sinceMs + 1_500; }

    /** Just below the crosshair, where lines to something start. */
    static Vec3 lineStart(WorldRender.Frame f) {
        var player = Minecraft.getInstance().player;
        return player == null ? f.cameraPos() : f.cameraPos().add(player.getLookAngle().scale(2)).add(0, -0.2, 0);
    }

    /** "Jungle Temple 120m" towards a place, readable from any distance. */
    static void farLabel(WorldRender.Frame f, String name, Vec3 pos, int color) {
        Vec3 cam = f.cameraPos(), to = pos.subtract(cam);
        double d = to.length();
        Vec3 at = d <= LABEL_FAR ? pos : cam.add(to.scale(LABEL_FAR / d));
        f.label(name + " " + Math.round(d) + "m", at, (float) Math.max(1, Math.min(d, LABEL_FAR) / 8), color);
    }
}
