package vi.modid.mixin;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vi.modid.core.Features;

/** Lets the crystal route read messages other mods print locally, which never arrive as server chat. */
@Mixin(ChatComponent.class)
public class ChatComponentMixin {
    @Inject(method = "addClientSystemMessage", at = @At("HEAD"))
    private void modbyvi$readLocalMessage(Component message, CallbackInfo ci) {
        if (Features.CRYSTAL_PATH != null) Features.CRYSTAL_PATH.onLocalMessage(message);
    }
}
