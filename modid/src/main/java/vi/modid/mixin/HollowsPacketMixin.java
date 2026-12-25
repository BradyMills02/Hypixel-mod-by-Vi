package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vi.modid.crystalhollows.HollowsEvents;

/**
 * Lets the Crystal Hollows tools see the particles, sounds and block changes the server sends: the Wishing Compass
 * trail, a treasure chest appearing and its lock. Changes nothing.
 */
@Mixin(ClientPacketListener.class)
public abstract class HollowsPacketMixin {
    // each of these is called on the network thread first, then again on the game's own thread

    @Inject(method = "handleParticleEvent", at = @At("HEAD"))
    private void modbyvi$hollowsParticle(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread())
            HollowsEvents.particle(packet.particle().getType(), packet.x(), packet.y(), packet.z());
    }

    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void modbyvi$hollowsSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread())
            HollowsEvents.sound(packet.getSound().value(), packet.getPitch());
    }

    @Inject(method = "handleBlockUpdate", at = @At("HEAD"))
    private void modbyvi$hollowsBlock(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) HollowsEvents.block(packet.getPos(), packet.getBlockState());
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("HEAD"))
    private void modbyvi$hollowsBlocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) packet.runUpdates(HollowsEvents::block);
    }
}
