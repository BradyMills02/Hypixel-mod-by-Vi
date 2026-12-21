package vi.modid.calendar;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/**
 * Shows today's SkyBlock date and upcoming event countdowns to the right of the real
 * "Calendar and Events" menu -- ported from Lodestone Profit Tracker, which only shows
 * this there rather than as an always-on HUD panel, so there's no position/move setting
 * here, just how many upcoming events to list.
 */
public class CalendarFeature extends Feature {
	public final Setting.Slider eventsShown = add(new Setting.Slider("events_shown", "Events Shown", 6, 3, 11, 1));

	public CalendarFeature() {
		super("skyblock_calendar", "SkyBlock Calendar",
				"SkyBlock date and event countdowns, shown next to the real Calendar and Events menu.",
				Category.EVENTS, "Calendar");
	}
}
