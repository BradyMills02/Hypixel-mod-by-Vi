package vi.modid.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;

import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.lodestone.inferno.InfernoMath;
import vi.modid.lodestone.inferno.InfernoMinionGroup;
import vi.modid.lodestone.inferno.InfernoMinionsFeature;
import vi.modid.lodestone.sacks.PendingCraftOffsets;
import vi.modid.lodestone.sacks.SackMessages;
import vi.modid.skyblock.Text;

/**
 * Minecraft-facing glue for Inferno Minions: Chili Pepper sack chat hook, tick hook,
 * HUD overlay showing the always-recomputed projected build math side by side with the
 * confirmed (real drops) total. Only Legendary fuel produces Chili Pepper, same as the
 * other 5 rare drops the projected math accounts for -- see the Feature's class doc for
 * which of those 5 this port's confirmed side doesn't track yet.
 */
public final class InfernoMinionsClient {
	private static final int BG = 0x00000000, TITLE = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
			GOLD = 0xFFFFD54F, GRAY = 0xFFAAAAAA, GREEN = 0xFF7CFC9C, RED = 0xFFFF6B6B;

	private static InfernoMinionsFeature feature;
	private static final PendingCraftOffsets CRAFT_OFFSETS = new PendingCraftOffsets();

	private record Row(String left, String right, int leftColor, int rightColor) {
	}

	private InfernoMinionsClient() {
	}

	public static void register(InfernoMinionsFeature f) {
		feature = f;

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (overlay || !feature.isEnabled()) {
				return;
			}
			if (feature.onlyPrivateIsland.get() && !HypixelLocation.isOnPrivateIsland()) {
				return;
			}
			String plain = message.getString();
			if (!plain.trim().startsWith("[Sacks]")) {
				SackMessages.ifSupercraftMessage(plain, (name, amount) -> {
					if ("Chili Pepper".equals(name)) {
						CRAFT_OFFSETS.record(name, amount);
					}
				});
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
		// through the locraw-based HypixelLocation check, respecting the existing
		// onlyPrivateIsland toggle rather than hardcoding it.
		HudManager.register(new HudWidget("Inferno Minion Profit", f.hudX, f.hudY, f.hudScale,
				() -> f.isEnabled() && (!f.onlyPrivateIsland.get() || HypixelLocation.isOnPrivateIsland()),
				InfernoMinionsClient::content)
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
		Minecraft mc = Minecraft.getInstance();
		List<Row> rows = new ArrayList<>();
		rows.add(new Row("Inferno Minions", "", TITLE, GRAY));

		if (preview) {
			rows.add(new Row(feature.mode.get(), "812K/day", WHITE, GREEN));
			rows.add(new Row("Revenue", "1.20M", WHITE, GREEN));
			rows.add(new Row("Cost", "400K", WHITE, RED));
			rows.add(new Row("Slot 1 (Legendary)", "23h 10m", WHITE, GREEN));
			return fixedContent(mc, rows);
		}

		List<InfernoMinionGroup> active = feature.activeGroups();
		if (active.isEmpty()) {
			rows.add(new Row("No minion slots configured", "", GRAY, GRAY));
			return fixedContent(mc, rows);
		}

		if (!feature.prices.isLoaded()) {
			rows.add(new Row(feature.prices.status(), "", vi.modid.skyblock.Text.rarityColor("SPECIAL"), GRAY));
		}

		var confirmedMode = feature.mode();
		double confirmedTotal = 0;
		for (var e : feature.confirmed.items(confirmedMode).entrySet()) {
			double unit = feature.prices.instantBuy(bazaarIdFor(e.getKey()));
			confirmedTotal += e.getValue().count * unit;
		}
		double fuelCost = 0, daysFueled = 0;
		var spentEntry = feature.fuelSpent.items(confirmedMode).get("fuel");
		if (spentEntry != null) {
			fuelCost = spentEntry.count;
		}
		var daysEntry = feature.fuelSpent.items(confirmedMode).get("days");
		if (daysEntry != null) {
			daysFueled = daysEntry.count;
		}
		double netProfit = confirmedTotal - fuelCost;
		double perDay = daysFueled > 0 ? netProfit / daysFueled : 0;

		rows.add(new Row(feature.mode.get(), Text.coins(perDay) + "/day", WHITE, perDay >= 0 ? GREEN : RED));
		rows.add(new Row("Revenue", Text.coins(confirmedTotal), WHITE, GREEN));
		rows.add(new Row("Cost", Text.coins(fuelCost), WHITE, RED));

		long now = System.currentTimeMillis();
		for (int i = 0; i < feature.groups.length; i++) {
			InfernoMinionGroup g = feature.groups[i];
			if (g.count <= 0) {
				continue;
			}
			String fuelName = feature.slotFuel[i].get();
			long remaining = InfernoMath.fuelRemainingMillis(g, now);
			String status = g.fuel.name().equals("NONE") ? "no fuel" : remaining > 0 ? InfernoMath.formatDuration(remaining) + " left" : "needs fuel";
			rows.add(new Row(String.format(Locale.ROOT, "Slot %d (%dx %s, %s)", i + 1, g.count, feature.slotTier[i].get(), fuelName), status, WHITE, GRAY));
		}

		return fixedContent(mc, rows);
	}

	private static String bazaarIdFor(String displayName) {
		return InfernoMinionsFeature.EDITABLE_ITEMS.getOrDefault(displayName, displayName);
	}

	private static HudWidget.Content fixedContent(Minecraft mc, List<Row> rows) {
		int pad = 4, gap = 12, lineH = mc.font.lineHeight + 2;
		int w = 0;
		for (Row r : rows) {
			w = Math.max(w, mc.font.width(r.left()) + (r.right().isEmpty() ? 0 : gap + mc.font.width(r.right())));
		}
		final int width = w + pad * 2, height = rows.size() * lineH + pad * 2 - 2;
		return new HudWidget.Content() {
			public int width() {
				return width;
			}

			public int height() {
				return height;
			}

			public void draw(GuiGraphicsExtractor g) {
				g.fill(0, 0, width, height, BG);
				int ty = pad;
				for (Row r : rows) {
					g.text(mc.font, r.left(), pad, ty, r.leftColor());
					if (!r.right().isEmpty()) {
						g.text(mc.font, r.right(), width - pad - mc.font.width(r.right()), ty, r.rightColor());
					}
					ty += lineH;
				}
			}
		};
	}
}
