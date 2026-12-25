package vi.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import vi.modid.client.PetWheelPassThrough;

/** Same for the chest picture and darkening behind the Pets menu. */
@Mixin(ContainerScreen.class)
public class PetWheelHideChestMixin {
	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
	private void modbyvi$hideChestBehindWheel(GuiGraphicsExtractor g, int mx, int my, float delta, CallbackInfo ci) {
		if (PetWheelPassThrough.hides(this)) ci.cancel();
	}
}
