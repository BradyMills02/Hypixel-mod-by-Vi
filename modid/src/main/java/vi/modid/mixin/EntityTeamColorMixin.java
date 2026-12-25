package vi.modid.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vi.modid.client.DianaHighlightClient;
import vi.modid.core.Features;
import vi.modid.party.PartyGlowClient;

/** Party Glow, Diana Mob Highlight and Golden Goblin Highlight: the outline colour comes from getTeamColor(). */
@Mixin(Entity.class)
public abstract class EntityTeamColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void modbyvi$glowColour(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        Integer diana = DianaHighlightClient.glowColour(self);
        Integer goblin = Features.GOLDEN_GOBLIN == null ? null : Features.GOLDEN_GOBLIN.glowColour(self);
        if (diana != null) cir.setReturnValue(diana);
        else if (goblin != null) cir.setReturnValue(goblin);
        else if (PartyGlowClient.shouldGlow(self)) cir.setReturnValue(PartyGlowClient.colour());
    }
}
