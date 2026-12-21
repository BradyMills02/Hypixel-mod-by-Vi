package vi.modid.client;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.util.CommonColors;

import vi.modid.calendar.CalendarFeature;
import vi.modid.calendar.SkyBlockCalendar;
import vi.modid.mixin.AbstractContainerScreenAccessor;

/**
 * Ported from Lodestone's CalendarMenuOverlay: the calendar only shows while the real
 * "Calendar and Events" menu is open, drawn to its right -- not an always-on HUD panel
 * like this repo's other trackers. Hooks the screen's own render pass directly ({@code
 * ScreenEvents.afterExtract}, the same mechanism HudManager uses to draw on top of a
 * vanilla screen) rather than registering a HudWidget, since this reacts to one specific
 * screen's title rather than rendering during normal gameplay.
 *
 * <p>Hovering an event line shows a small tooltip with the real local date/time it
 * actually happens at ("Tuesday 22nd 10:30am"), computed from that event's own real
 * epoch-ms timestamp.
 */
public final class CalendarClient {
	private static final String MENU_TITLE = "Calendar and Events";
	private static final int PADDING = 6;
	private static final DateTimeFormatter HOVER_TIME_FORMAT = DateTimeFormatter.ofPattern("h:mma", Locale.ROOT);

	private static CalendarFeature feature;

	private record EventRow(int y1, int y2, long atMillis) {
	}

	private CalendarClient() {
	}

	public static void register(CalendarFeature f) {
		feature = f;
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}
			if (!MENU_TITLE.equals(containerScreen.getTitle().getString())) {
				return;
			}
			ScreenEvents.afterExtract(screen).register(CalendarClient::render);
		});
	}

	private static void render(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickProgress) {
		if (!feature.isEnabled() || !(screen instanceof AbstractContainerScreenAccessor accessor)) {
			return;
		}

		Font font = Minecraft.getInstance().font;
		int x = accessor.modbyvi$getLeftPos() + accessor.modbyvi$getImageWidth() + 10;
		int y = accessor.modbyvi$getTopPos();

		long now = System.currentTimeMillis();
		SkyBlockCalendar.Date date = SkyBlockCalendar.date(now);
		graphics.text(font, date.text(), x, y, CommonColors.WHITE);
		y += font.lineHeight + PADDING;

		List<SkyBlockCalendar.Occurrence> upcoming = SkyBlockCalendar.upcoming(now);
		int shown = Math.min((int) Math.round(feature.eventsShown.get()), upcoming.size());
		List<EventRow> rows = new ArrayList<>();
		for (int i = 0; i < shown; i++) {
			SkyBlockCalendar.Occurrence occurrence = upcoming.get(i);
			long at;
			if (occurrence.active(now)) {
				at = occurrence.end();
				graphics.text(font, occurrence.name() + " -- " + format(occurrence.end() - now) + " left", x, y, CommonColors.GREEN);
			} else {
				at = occurrence.start();
				graphics.text(font, occurrence.name() + " in " + format(occurrence.start() - now), x, y, CommonColors.LIGHT_GRAY);
			}
			rows.add(new EventRow(y, y + font.lineHeight, at));
			y += font.lineHeight + 2;
		}

		for (EventRow row : rows) {
			if (mouseY >= row.y1() && mouseY < row.y2() && mouseX >= x) {
				String hover = formatLocal(row.atMillis());
				int hoverX = mouseX + 10;
				int hoverY = mouseY;
				graphics.fill(hoverX - 3, hoverY - 2, hoverX + font.width(hover) + 3, hoverY + font.lineHeight + 2, 0xE0000000);
				graphics.text(font, hover, hoverX, hoverY, CommonColors.WHITE);
				break;
			}
		}
	}

	private static String format(long millis) {
		long totalMinutes = Math.max(0, millis) / 60_000;
		long days = totalMinutes / (60 * 24);
		long hours = (totalMinutes / 60) % 24;
		long minutes = totalMinutes % 60;
		if (days > 0) {
			return String.format(Locale.ROOT, "%dd %dh", days, hours);
		}
		if (hours > 0) {
			return String.format(Locale.ROOT, "%dh %02dm", hours, minutes);
		}
		return String.format(Locale.ROOT, "%dm", minutes);
	}

	private static String formatLocal(long epochMillis) {
		ZonedDateTime time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault());
		String dayName = time.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ROOT);
		int day = time.getDayOfMonth();
		String clock = time.format(HOVER_TIME_FORMAT).toLowerCase(Locale.ROOT);
		return dayName + " " + day + ordinal(day) + " " + clock;
	}

	private static String ordinal(int day) {
		if (day >= 11 && day <= 13) {
			return "th";
		}
		return switch (day % 10) {
			case 1 -> "st";
			case 2 -> "nd";
			case 3 -> "rd";
			default -> "th";
		};
	}
}
