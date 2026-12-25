package vi.modid.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vi.modid.client.ItemSearchClient;

/** The game's Friends List uses O, the same key as Item Search. On SkyBlock, Item Search wins. */
@Mixin(Minecraft.class)
public abstract class FriendsKeyMixin {
    @Inject(method = "toggleFriendsScreen", at = @At("HEAD"), cancellable = true)
    private void modbyvi$searchInstead(CallbackInfoReturnable<Boolean> cir) {
        if (ItemSearchClient.takeFriendsKey()) cir.setReturnValue(true);
    }
}
