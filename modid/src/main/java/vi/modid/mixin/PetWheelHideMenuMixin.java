package vi.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import vi.modid.client.PetWheelPassThrough;

/** Leaves the Pets menu undrawn while the pet wheel is standing in front of it. */
@Mixin(AbstractContainerScreen.class)
public class PetWheelHideMenuMixin {
	@Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
	private void modbyvi$hideBehindWheel(GuiGraphicsExtractor g, int mx, int my, float delta, CallbackInfo ci) {
		if (PetWheelPassThrough.hides(this)) ci.cancel();
	}

	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void modbyvi$hideTooltipBehindWheel(GuiGraphicsExtractor g, int mx, int my, CallbackInfo ci) {
		if (PetWheelPassThrough.hides(this)) ci.cancel();
	}
}
