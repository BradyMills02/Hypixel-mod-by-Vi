package vi.modid.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vi.modid.party.PartyGlowClient;

/** Party Glow: the outline colour comes from getTeamColor(), so party members get the chosen colour. */
@Mixin(Entity.class)
public abstract class EntityTeamColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void modbyvi$partyColour(CallbackInfoReturnable<Integer> cir) {
        if (PartyGlowClient.shouldGlow((Entity) (Object) this)) cir.setReturnValue(PartyGlowClient.colour());
    }
}
