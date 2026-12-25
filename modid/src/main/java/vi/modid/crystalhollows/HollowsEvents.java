package vi.modid.crystalhollows;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.state.BlockState;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;

/** Hands what the server sends (see HollowsPacketMixin) to the tools that want it, only while in the Hollows. */
public final class HollowsEvents {
    private static boolean failed;

    private HollowsEvents() {}

    private static boolean here() { return Features.CH_STATE != null && Features.CH_STATE.inCrystalHollows(); }

    /** These run inside the game's own packet handling, so a mistake of ours must never reach it. */
    private static void safely(Runnable r) {
        try { r.run(); }
        catch (RuntimeException e) {
            if (!failed) SkyHubClient.LOGGER.warn("[crystal hollows] a tool failed on a server event", e);
            failed = true;
        }
    }

    public static void particle(ParticleType<?> type, double x, double y, double z) {
        if (!here()) return;
        safely(() -> {
            Features.WISHING_COMPASS.onParticle(type, x, y, z);
            Features.POWDER_CHESTS.onParticle(type, x, y, z);
        });
    }

    public static void sound(SoundEvent sound, float pitch) {
        if (here()) safely(() -> Features.POWDER_CHESTS.onSound(sound, pitch));
    }

    public static void block(BlockPos pos, BlockState state) {
        if (here()) safely(() -> Features.POWDER_CHESTS.onBlock(pos.immutable(), state));
    }
}
