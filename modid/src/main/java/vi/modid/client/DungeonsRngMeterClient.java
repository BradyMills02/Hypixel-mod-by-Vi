package vi.modid.client;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.lodestone.dungeons.DungeonsRngMeterFeature;
import vi.modid.lodestone.dungeons.DungeonsRngMeterState;

/**
 * Minecraft-facing glue for the Dungeons RNG Meter: chat hook (selection + floor header +
 * score line, confirmed real chat formats) and the per-floor menu read (the one real
 * anchor this feature has), plus the HUD status line.
 */
public final class DungeonsRngMeterClient {
	private static final Pattern SELECTION_PATTERN = Pattern.compile("You set your (.+) RNG Meter to drop (.+)!");
	private static final Pattern FLOOR_HEADER_PATTERN = Pattern.compile("(Master Mode )?The Catacombs - Floor ([IVXLCDM]+)( Stats)?");
	private static final Pattern SCORE_PATTERN = Pattern.compile("Team Score: ([\\d,]+) \\(([^)]+)\\).*");
	private static final Pattern MENU_TITLE_PATTERN = Pattern.compile("Catacombs \\(([A-Z]\\d+)\\) RNG Meter");
	private static final Pattern PROGRESS_PATTERN = Pattern.compile("Progress: ([\\d.]+)%");
	private static final Pattern STORED_REQUIRED_PATTERN = Pattern.compile("\\s*([\\d,]+(?:\\.\\d+)?[km]?)/([\\d,]+(?:\\.\\d+)?[km]?)\\s*");

	private static DungeonsRngMeterFeature feature;
	private static String pendingFloorLabel;

	private DungeonsRngMeterClient() {
	}

	public static void register(DungeonsRngMeterFeature f) {
		feature = f;

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!feature.isEnabled()) {
				return;
			}
			String text = message.getString().trim();

			Matcher selectionMatcher = SELECTION_PATTERN.matcher(text);
			if (selectionMatcher.matches()) {
				String floorLabel = floorCodeFrom(selectionMatcher.group(1));
				if (floorLabel != null) {
					feature.state.onSelected(floorLabel, selectionMatcher.group(2));
					if (feature.debug.get()) {
						DungeonsRngMeterFeature.LOGGER.info("[DungeonsRngMeter] {} set to drop {}", floorLabel, selectionMatcher.group(2));
					}
				}
				return;
			}

			Matcher headerMatcher = FLOOR_HEADER_PATTERN.matcher(text);
			if (headerMatcher.matches()) {
				if (headerMatcher.group(3) != null) {
					pendingFloorLabel = null;
				} else {
					boolean masterMode = headerMatcher.group(1) != null;
					pendingFloorLabel = (masterMode ? "M" : "F") + romanToInt(headerMatcher.group(2));
				}
				return;
			}

			Matcher scoreMatcher = SCORE_PATTERN.matcher(text);
			if (scoreMatcher.matches() && pendingFloorLabel != null) {
				long score = Long.parseLong(scoreMatcher.group(1).replace(",", ""));
				String grade = scoreMatcher.group(2);
				if (feature.debug.get()) {
					DungeonsRngMeterFeature.LOGGER.info("[DungeonsRngMeter] score line: floor={} score={} grade={}", pendingFloorLabel, score, grade);
				}
				feature.state.onRunCompleted(pendingFloorLabel, score, grade);
				pendingFloorLabel = null;
			}
		});

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!feature.isEnabled() || !(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			Matcher titleMatcher = MENU_TITLE_PATTERN.matcher(containerScreen.getTitle().getString());
			if (!titleMatcher.matches()) {
				return;
			}
			String floorLabel = titleMatcher.group(1);
			scanAndRepeat(client, containerScreen, floorLabel, 0);
		});

		// Where.ANYWHERE on purpose, same reasoning as Glacite Tunnels -- real gating goes
		// through the locraw-based HypixelLocation check, matching Lodestone's own
		// DungeonsRngMeterOverlay (shows in the Dungeon Hub or an active Catacombs run).
		HudManager.register(new HudWidget("Dungeons RNG Meter", f.hudX, f.hudY, f.hudScale,
				() -> f.isEnabled() && (HypixelLocation.isInDungeonHub() || HypixelLocation.isInDungeon()),
				DungeonsRngMeterClient::content)
				.where(HudWidget.Where.ANYWHERE).when(HudWidget.When.DUNGEON));
	}

	private static void scanAndRepeat(Minecraft client, AbstractContainerScreen<?> containerScreen, String floorLabel, int repeatIndex) {
		scan(client, containerScreen, floorLabel);
		if (repeatIndex >= 6) {
			return;
		}
		client.schedule(() -> scheduleTicksLater(client, 9, () -> {
			if (client.gui.screen() == containerScreen) {
				scanAndRepeat(client, containerScreen, floorLabel, repeatIndex + 1);
			}
		}));
	}

	private static void scheduleTicksLater(Minecraft client, int ticksLeft, Runnable task) {
		if (ticksLeft > 0) {
			client.schedule(() -> scheduleTicksLater(client, ticksLeft - 1, task));
		} else {
			task.run();
		}
	}

	private static void scan(Minecraft client, AbstractContainerScreen<?> containerScreen, String floorLabel) {
		Item.TooltipContext tooltipContext = client.level != null ? Item.TooltipContext.of(client.level) : Item.TooltipContext.EMPTY;
		for (Slot slot : containerScreen.getMenu().slots) {
			ItemStack stack = slot.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			List<Component> tooltip = stack.getTooltipLines(tooltipContext, client.player, TooltipFlag.NORMAL);
			if (parseMeterInfo(tooltip, floorLabel)) {
				return;
			}
		}
	}

	private static boolean parseMeterInfo(List<Component> tooltip, String floorLabel) {
		Double progress = null;
		Long stored = null;
		Long required = null;
		String itemName = null;
		boolean nextLineIsItemName = false;

		for (Component component : tooltip) {
			String line = component.getString();
			if (nextLineIsItemName) {
				if (!line.isBlank()) {
					itemName = line;
					nextLineIsItemName = false;
				}
				continue;
			}
			if ("Selected Drop".equals(line)) {
				nextLineIsItemName = true;
				continue;
			}
			Matcher progressMatcher = PROGRESS_PATTERN.matcher(line);
			if (progressMatcher.find()) {
				progress = Double.parseDouble(progressMatcher.group(1));
				continue;
			}
			Matcher storedRequiredMatcher = STORED_REQUIRED_PATTERN.matcher(line);
			if (storedRequiredMatcher.matches()) {
				Long parsedStored = parseAbbreviatedNumber(storedRequiredMatcher.group(1));
				Long parsedRequired = parseAbbreviatedNumber(storedRequiredMatcher.group(2));
				if (parsedStored != null && parsedRequired != null) {
					stored = parsedStored;
					required = parsedRequired;
				}
			}
		}

		if (progress == null || stored == null || required == null || itemName == null) {
			return false;
		}
		if (feature.debug.get()) {
			DungeonsRngMeterFeature.LOGGER.info("[DungeonsRngMeter] floor {} menu read: item={} progress={}% stored={} required={}",
					floorLabel, itemName, progress, stored, required);
		}
		feature.state.onMenuRead(floorLabel, itemName, progress, stored, required);
		return true;
	}

	private static Long parseAbbreviatedNumber(String text) {
		String cleaned = text.replace(",", "");
		double multiplier = 1;
		if (cleaned.endsWith("k")) {
			multiplier = 1_000;
			cleaned = cleaned.substring(0, cleaned.length() - 1);
		} else if (cleaned.endsWith("m")) {
			multiplier = 1_000_000;
			cleaned = cleaned.substring(0, cleaned.length() - 1);
		}
		try {
			return Math.round(Double.parseDouble(cleaned) * multiplier);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String floorCodeFrom(String rawLabel) {
		int open = rawLabel.indexOf('(');
		int close = rawLabel.indexOf(')');
		if (open < 0 || close < 0 || close <= open) {
			return null;
		}
		return rawLabel.substring(open + 1, close);
	}

	private static int romanToInt(String roman) {
		int total = 0;
		int previousValue = 0;
		for (int i = roman.length() - 1; i >= 0; i--) {
			int value = romanDigitValue(roman.charAt(i));
			total += value < previousValue ? -value : value;
			previousValue = value;
		}
		return total;
	}

	private static int romanDigitValue(char digit) {
		return switch (digit) {
			case 'I' -> 1;
			case 'V' -> 5;
			case 'X' -> 10;
			case 'L' -> 50;
			case 'C' -> 100;
			case 'D' -> 500;
			case 'M' -> 1000;
			default -> 0;
		};
	}

	private static HudWidget.Content content(boolean preview) {
		Minecraft mc = Minecraft.getInstance();
		String line;
		int color;
		if (preview) {
			line = "M3: First Master Star -- 62.4% (est.)";
			color = 0xFFFFD54F;
		} else {
			var current = feature.state.mostRecentActiveFloor();
			if (current == null) {
				line = "No floor currently selected";
				color = 0xFFAAAAAA;
			} else {
				DungeonsRngMeterState.Entry entry = current.getValue();
				Double estimate = feature.state.estimatedPercent(current.getKey());
				String percentText = estimate != null ? String.format(java.util.Locale.ROOT, "%.1f%% (est.)", estimate) : "not calibrated yet -- open the real menu once";
				line = current.getKey() + ": " + entry.itemName + " -- " + percentText;
				int threshold = (int) Math.round(feature.deselectThresholdPercent.get());
				color = estimate == null ? 0xFFAAAAAA : estimate >= threshold ? 0xFFFF5555 : estimate >= threshold - 15 ? 0xFFFFD54F : 0xFF7CFC9C;
			}
		}

		final String finalLine = line;
		final int finalColor = color;
		int w = mc.font.width(finalLine) + 8;
		int h = mc.font.lineHeight + 6;
		return new HudWidget.Content() {
			public int width() {
				return w;
			}

			public int height() {
				return h;
			}

			public void draw(GuiGraphicsExtractor g) {
				g.fill(0, 0, w, h, 0x00000000);
				g.text(mc.font, finalLine, 4, 3, finalColor);
			}
		};
	}
}
