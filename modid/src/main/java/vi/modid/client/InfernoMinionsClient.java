package vi.modid.client;

import java.util.Locale;
import java.util.function.BiConsumer;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.ChatFormatting;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import vi.modid.lodestone.PeriodTracker;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.lodestone.inferno.InfernoMath;
import vi.modid.lodestone.inferno.InfernoMinionGroup;
import vi.modid.lodestone.inferno.InfernoMinionsFeature;
import vi.modid.lodestone.sacks.PendingCraftOffsets;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.skyblock.Text;
import vi.modid.tracker.TrackerUi;

/**
 * Minecraft-facing glue for Inferno Minions: Chili Pepper sack chat hook, tick hook, commands
 * and the HUD overlay with the profit from real drops. Only Legendary fuel produces Chili
 * Pepper, same as 5 other rare drops -- see the Feature's class doc for why those aren't
 * tracked yet.
 */
public final class InfernoMinionsClient {
	private static InfernoMinionsFeature feature;
	private static final PendingCraftOffsets CRAFT_OFFSETS = new PendingCraftOffsets();

	private static ItemStack icon;

	private InfernoMinionsClient() {
	}

	public static void register(InfernoMinionsFeature f) {
		feature = f;

		vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
			if (overlay || !feature.isEnabled()) {
				return;
			}
			if (feature.onlyPrivateIsland.get() && !HypixelLocation.isOnPrivateIsland()) {
				return;
			}
			String plain = message.getString();
			if (!plain.trim().startsWith("[Sacks]")) {
				BiConsumer<String, Long> notFromMinions = (name, amount) -> {
					if ("Chili Pepper".equals(name)) {
						CRAFT_OFFSETS.record(name, amount);
					}
				};
				SackMessages.ifSupercraftMessage(plain, notFromMinions);
				SackMessages.ifBazaarItems(plain, notFromMinions);
				return;
			}
			String hover = Text.allHoverText(message);
			if (hover == null) {
				return;
			}
			if (feature.debug.get()) {
				InfernoMinionsFeature.LOGGER.info("[InfernoSacks] '{}' hover: '{}'", plain, hover);
			}
			SackMessages.forEachAddedItem(hover, (name, amount) -> {
				if (!"Chili Pepper".equals(name)) {
					return;
				}
				long net = CRAFT_OFFSETS.consume(name, amount);
				if (net > 0) {
					feature.confirmed.addDelta(name, net, feature.pauseMs());
				}
			});
		});

		ClientTickEvents.END_CLIENT_TICK.register(mc -> feature.tick());

		// Where.ANYWHERE on purpose, same reasoning as Glacite Tunnels -- real gating goes
		// through the HypixelLocation check, respecting the existing
		// onlyPrivateIsland toggle rather than hardcoding it.
		HudManager.register(new HudWidget("Inferno Minion Profit", f.hudX, f.hudY, f.hudScale,
				() -> f.isEnabled() && f.showPanel.get() && (!f.onlyPrivateIsland.get() || HypixelLocation.isOnPrivateIsland()),
				InfernoMinionsClient::content).interactive()
				.where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));

		registerCommands();
	}

	/**
	 * Keeps {@code /lodestone inferno fuel <slot> <rare|epic|legendary> [days]} working
	 * exactly as before -- ported as its own command tree (not folded into this repo's
	 * own command namespace) since that's the literal chat text a keybind/macro fires.
	 */
	private static void registerCommands() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("lodestone")
						.then(ClientCommands.literal("inferno")
								.then(ClientCommands.literal("fuel")
										.then(ClientCommands.argument("slot", IntegerArgumentType.integer(1, 8))
												.then(fuelTypeNode("rare"))
												.then(fuelTypeNode("epic"))
												.then(fuelTypeNode("legendary"))))
								.then(ClientCommands.literal("unfuel")
										.then(ClientCommands.argument("slot", IntegerArgumentType.integer(1, 8))
												.then(ClientCommands.argument("days", IntegerArgumentType.integer(1))
														.executes(InfernoMinionsClient::runUnfuelCommand))))
								.then(ClientCommands.literal("reset")
										.executes(InfernoMinionsClient::runResetCommand))
								.then(ClientCommands.literal("edit")
										.then(ClientCommands.argument("item", StringArgumentType.word())
												.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
														InfernoMinionsFeature.EDITABLE_ITEMS.values(), builder))
												.then(ClientCommands.argument("amount", IntegerArgumentType.integer())
														.executes(InfernoMinionsClient::runEditCommand)))))));
	}

	private static int runUnfuelCommand(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx) {
		int slot = IntegerArgumentType.getInteger(ctx, "slot");
		int days = IntegerArgumentType.getInteger(ctx, "days");
		String feedback = feature.commandUnfuel(slot, days);
		ctx.getSource().sendFeedback(Component.literal(feedback).withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int runResetCommand(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx) {
		feature.resetCurrent();
		ctx.getSource().sendFeedback(Component.literal("Inferno Minion profit reset.").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int runEditCommand(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx) {
		String item = StringArgumentType.getString(ctx, "item");
		int amount = IntegerArgumentType.getInteger(ctx, "amount");
		String feedback = feature.commandEdit(item, amount);
		ctx.getSource().sendFeedback(Component.literal(feedback).withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static com.mojang.brigadier.builder.ArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource, ?> fuelTypeNode(String fuelName) {
		return ClientCommands.literal(fuelName)
				.executes(ctx -> runFuelCommand(ctx, fuelName, 1))
				.then(ClientCommands.argument("days", IntegerArgumentType.integer(1))
						.executes(ctx -> runFuelCommand(ctx, fuelName, IntegerArgumentType.getInteger(ctx, "days"))));
	}

	private static int runFuelCommand(com.mojang.brigadier.context.CommandContext<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> ctx, String fuelName, int days) {
		int slot = IntegerArgumentType.getInteger(ctx, "slot");
		String feedback = feature.commandFuel(slot, fuelName, days);
		ctx.getSource().sendFeedback(Component.literal(feedback).withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static HudWidget.Content content(boolean preview) {
		if (icon == null) icon = new ItemStack(Items.BLAZE_POWDER);
		Panel p = new Panel("Inferno Minions", Panel.BLUE, icon);

		if (preview) {
			p.line("Chili Pepper", Panel.WHITE, "x12", Panel.AQUA, "1.20M", Panel.GOLD);
			p.divider();
			p.line("Fuel used", Panel.LABEL, "400K", Panel.RED, "", Panel.GRAY);
			p.line("Profit", Panel.LABEL, "800K", Panel.GREEN, "812K/day", Panel.AQUA);
			p.line("Time", Panel.LABEL, "23h 10m", Panel.WHITE, "", Panel.GRAY);
			return footer(p);
		}

		if (feature.activeGroups().isEmpty()) {
			p.note("No minion slots configured", Panel.GRAY);
			return footer(p);
		}

		var mode = feature.mode();
		double revenue = 0, keep = 1 - vi.modid.core.Features.MOD_SETTINGS.taxFraction();
		for (var e : feature.confirmed.items(mode).entrySet()) {
			double value = e.getValue().count * feature.prices.instantBuy(bazaarIdFor(e.getKey())) * keep;
			revenue += value;
			p.line(e.getKey(), Panel.WHITE, "x" + Text.count((long) e.getValue().count), Panel.AQUA, Text.coins(value), Panel.GOLD);
		}
		p.divider();
		long now = System.currentTimeMillis();
		double fuel = feature.fuelLog.fuelUsed(mode, now);
		double perDay = feature.fuelLog.perDay(mode, revenue, now);
		p.line("Revenue", Panel.LABEL, Text.coins(revenue), Panel.GREEN, "", Panel.GRAY);
		p.line("Fuel used", Panel.LABEL, Text.coins(fuel), Panel.RED, "", Panel.GRAY);
		p.line("Profit", Panel.LABEL, Text.coins(revenue - fuel), revenue >= fuel ? Panel.GREEN : Panel.RED,
				Text.coins(perDay) + "/day", Panel.AQUA);
		p.line("Time", Panel.LABEL, Text.duration(feature.confirmed.activeMs(mode, feature.pauseMs())), Panel.WHITE,
				feature.confirmed.isPaused(mode, feature.pauseMs()) ? "Paused" : "", Panel.GRAY);
		if (!feature.prices.isLoaded()) {
			p.note(feature.prices.status(), Panel.RED);
		}

		p.divider();
		for (int i = 0; i < feature.groups.length; i++) {
			InfernoMinionGroup g = feature.groups[i];
			if (g.count <= 0) {
				continue;
			}
			String fuelName = feature.slotFuel[i].get();
			long remaining = InfernoMath.fuelRemainingMillis(g, now);
			String status = g.fuel.name().equals("NONE") ? "no fuel" : remaining > 0 ? InfernoMath.formatDuration(remaining) + " left" : "needs fuel";
			p.line(String.format(Locale.ROOT, "Slot %d (%dx %s, %s)", i + 1, g.count, feature.slotTier[i].get(), fuelName),
					Panel.WHITE, "", Panel.GRAY, status, Panel.GRAY);
		}
		return footer(p);
	}

	private static HudWidget.Content footer(Panel p) {
		return TrackerUi.footer(p, feature.view, feature.resetArm, feature::resetSession).build();
	}

	/** For the Profit Summary: {confirmed profit, profit per hour, fuel used}, worked out the same way as the panel. */
	public static double[] summary(PeriodTracker.Mode mode) {
		feature.prices.tick();
		feature.confirmed.tick(); // starts a new day even while the tracker is off
		long now = System.currentTimeMillis();
		double revenue = 0, keep = 1 - vi.modid.core.Features.MOD_SETTINGS.taxFraction();
		for (var e : feature.confirmed.items(mode).entrySet()) {
			revenue += e.getValue().count * feature.prices.instantBuy(bazaarIdFor(e.getKey())) * keep;
		}
		double fuel = feature.fuelLog.fuelUsed(mode, now);
		return new double[]{revenue - fuel, feature.fuelLog.perDay(mode, revenue, now) / 24, fuel};
	}

	private static String bazaarIdFor(String displayName) {
		return InfernoMinionsFeature.EDITABLE_ITEMS.getOrDefault(displayName, displayName);
	}
}
