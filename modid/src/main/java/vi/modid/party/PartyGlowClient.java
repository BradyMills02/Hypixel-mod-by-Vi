package vi.modid.party;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import vi.modid.skyblock.Text;

import java.util.HashSet;
import java.util.Set;

/**
 * Works out, once per tick, which player entities should glow. The two mixins
 * ({@code MinecraftGlowMixin}, {@code EntityTeamColorMixin}) only look the entity up in that set,
 * so the per-frame cost is a hash lookup.
 */
public final class PartyGlowClient {
    private static PartyGlowFeature feature;
    private static Set<Integer> glowing = new HashSet<>();

    private PartyGlowClient() {}

    public static void register(PartyGlowFeature f) {
        feature = f;
        PartyTracker.init(f);
        PartyModApi.init();
        ClientTickEvents.END_CLIENT_TICK.register(PartyGlowClient::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) PartyTracker.onChat(Text.strip(message.getString()));
        });
        // Leaving the server (not just switching lobbies) ends any party we knew about.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PartyTracker.clear());
    }

    private static void tick(Minecraft mc) {
        PartyTracker.tick();
        Set<Integer> next = new HashSet<>();
        if (feature.isEnabled() && mc.level != null && mc.player != null && !PartyTracker.isEmpty()) {
            double max = feature.maxDistance.get();
            boolean walls = feature.throughWalls.get();
            for (Player p : mc.level.players()) {
                if (p == mc.player) continue;
                if (!PartyTracker.isMember(p.getUUID(), p.getName().getString())) continue;
                if (max > 0 && p.distanceTo(mc.player) > max) continue;
                // Without "through walls", only glow someone you could already see.
                if (!walls && !mc.player.hasLineOfSight(p)) continue;
                next.add(p.getId());
            }
        }
        glowing = next;
    }

    /** Used by the mixins. */
    public static boolean shouldGlow(Entity e) {
        return !glowing.isEmpty() && glowing.contains(e.getId());
    }

    public static int colour() { return feature.rgb(); }
}
