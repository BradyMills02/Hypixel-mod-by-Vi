package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vi.modid.client.BurrowFinderClient;

/**
 * Burrow Finder: reads the particles the server sends for burrows, arrows and the spade. Changes nothing. Read here and
 * not where they are drawn, so it also works with particles turned down in the video settings.
 */
@Mixin(ClientPacketListener.class)
public abstract class BurrowParticleMixin {
    @Inject(method = "handleParticleEvent", at = @At("HEAD"))
    private void modbyvi$burrowParticle(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        // called on the network thread first, then again on the game's own thread
        if (Minecraft.getInstance().isSameThread()) BurrowFinderClient.onParticle(packet);
    }
}
