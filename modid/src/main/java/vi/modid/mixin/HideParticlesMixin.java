package vi.modid.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vi.modid.render.HiddenParticles;

/**
 * Leaves out the particles {@link HiddenParticles} says to hide. Done here, at the last step before one is drawn and
 * after other mods (high priority number), so everything that reads the server's particle messages still gets them.
 */
@Mixin(value = ParticleEngine.class, priority = 2000)
public abstract class HideParticlesMixin {
    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void modbyvi$hide(ParticleOptions particle, double x, double y, double z, double xa, double ya, double za,
                              CallbackInfoReturnable<Particle> cir) {
        if (HiddenParticles.hides(particle, x, y, z)) cir.setReturnValue(null);
    }
}
