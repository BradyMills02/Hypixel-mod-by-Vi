package vi.modid.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/** Exposes a container screen's own box position/size, ported from Lodestone -- needed so
 * CalendarMenuOverlay can draw to the right of the real "Calendar and Events" menu. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
	@Accessor("leftPos")
	int modbyvi$getLeftPos();

	@Accessor("topPos")
	int modbyvi$getTopPos();

	@Accessor("imageWidth")
	int modbyvi$getImageWidth();
}
