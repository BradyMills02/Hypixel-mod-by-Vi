package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vi.modid.client.DianaHighlightClient;

/** Diana Mob Highlight: reads the angry villager particles that mark which Siamese Lynx can be hit. Changes nothing. */
@Mixin(ClientPacketListener.class)
public abstract class AngryParticleMixin {
    @Inject(method = "handleParticleEvent", at = @At("HEAD"))
    private void modbyvi$angryParticle(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        // called on the network thread first, then again on the game's own thread
        if (Minecraft.getInstance().isSameThread() && packet.getParticle().getType() == ParticleTypes.ANGRY_VILLAGER)
            DianaHighlightClient.onAngryParticle(packet.getX(), packet.getY(), packet.getZ());
    }
}
