package vi.modid.slayer;

import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.TeamColor;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

/**
 * Highlights the current wolf-slayer target with the real vanilla glow outline (the same
 * client-only mechanism a Spectral Arrow uses) instead of a drawn box, ported from
 * Lodestone's SvenPossessedWolfHighlight. Yellow while the target is only a best guess
 * (phase 2, not yet confirmed), green once a strong tell confirms it -- two scoreboard
 * teams so the colour can flip without ever un-glowing the entity in between.
 */
public final class SvenGlowHighlight {
	private static final String LIKELY_TEAM = "modbyviSvenLikely";
	private static final String CONFIRMED_TEAM = "modbyviSvenConfirmed";

	private static int glowingEntityId = -1;
	private static boolean glowingConfirmed;

	private SvenGlowHighlight() {
	}

	public static void register(SvenT5Feature feature, SvenT5Tracker tracker) {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> update(feature, tracker));
	}

	/** For the glow mixin: setGlowingTag alone does nothing on the client. */
	public static boolean shouldGlow(Entity entity) {
		return entity.getId() == glowingEntityId;
	}

	private static void update(SvenT5Feature feature, SvenT5Tracker tracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || !feature.isEnabled() || !tracker.active()) {
			clear(mc);
			return;
		}

		// while Sven is out, the boss is what to hit, so no pup glows
		SvenT5Tracker.Chief target = tracker.bossHidden() ? tracker.target() : null;
		SvenT5Tracker.Pup pup = target == null ? null : tracker.pups().get(target);
		Entity body = pup == null ? null : pup.body;
		// Only glow what you can already see: the vanilla outline would otherwise show through walls.
		if (!(body instanceof LivingEntity target5Entity) || mc.player == null || !mc.player.hasLineOfSight(body)) {
			clear(mc);
			return;
		}

		boolean confirmed = tracker.confirmed();
		if (target5Entity.getId() == glowingEntityId && confirmed == glowingConfirmed) {
			return;
		}

		clear(mc);
		Scoreboard scoreboard = mc.level.getScoreboard();
		PlayerTeam team = team(scoreboard, confirmed);
		target5Entity.setGlowingTag(true);
		scoreboard.addPlayerToTeam(target5Entity.getScoreboardName(), team);
		glowingEntityId = target5Entity.getId();
		glowingConfirmed = confirmed;
	}

	private static PlayerTeam team(Scoreboard scoreboard, boolean confirmed) {
		String name = confirmed ? CONFIRMED_TEAM : LIKELY_TEAM;
		PlayerTeam team = scoreboard.getPlayerTeam(name);
		if (team == null) {
			team = scoreboard.addPlayerTeam(name);
			team.setColor(Optional.of(confirmed ? TeamColor.GREEN : TeamColor.YELLOW));
		}
		return team;
	}

	private static void clear(Minecraft mc) {
		if (glowingEntityId == -1) {
			return;
		}
		if (mc.level != null) {
			Entity e = mc.level.getEntity(glowingEntityId);
			if (e != null) {
				e.setGlowingTag(false);
				mc.level.getScoreboard().removePlayerFromTeam(e.getScoreboardName());
			}
		}
		glowingEntityId = -1;
	}
}
