package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vi.modid.client.SecretsTaken;

/** Lets Dungeon Waypoints hear a secret bat die, also with the game's sound off. Changes nothing. */
@Mixin(ClientPacketListener.class)
public abstract class DungeonSoundMixin {
    @Inject(method = "handleSoundEvent", at = @At("HEAD"))
    private void modbyvi$dungeonSound(ClientboundSoundPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) SecretsTaken.sound(packet); // the first call is on the network thread
    }
}
