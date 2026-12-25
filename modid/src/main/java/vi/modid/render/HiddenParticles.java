package vi.modid.render;

import net.minecraft.core.particles.ParticleOptions;
import vi.modid.core.Features;

import java.util.ArrayList;
import java.util.List;

/**
 * The one place that decides which particles are not drawn. A feature that hides some adds a rule here and nowhere
 * else, so "Show All Hidden Particles" on the Dev tab brings every one of them back.
 */
public final class HiddenParticles {
    public interface Rule {
        /** True to not draw this particle. Called for every particle, so check its type first. */
        boolean hides(ParticleOptions particle, double x, double y, double z);
    }

    private static final List<Rule> RULES = new ArrayList<>();

    private HiddenParticles() {}

    /** Call once, when the feature registers. */
    public static void register(Rule rule) { RULES.add(rule); }

    public static boolean hides(ParticleOptions particle, double x, double y, double z) {
        if (RULES.isEmpty() || Features.MOD_SETTINGS.showParticles.get()) return false;
        for (Rule r : RULES) if (r.hides(particle, x, y, z)) return true;
        return false;
    }
}
