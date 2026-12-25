package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vi.modid.client.DianaHighlightClient;
import vi.modid.party.PartyGlowClient;

/** Party Glow and Diana Mob Highlight: gives the chosen entities the vanilla glowing outline. */
@Mixin(Minecraft.class)
public abstract class MinecraftGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void modbyvi$glow(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (PartyGlowClient.shouldGlow(entity) || DianaHighlightClient.glowColour(entity) != null) cir.setReturnValue(true);
    }
}
