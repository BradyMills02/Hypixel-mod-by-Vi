package vi.modid.calendar;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** HUD panel with today's SkyBlock date and countdowns to recurring events, plus optional chat reminders. */
public class CalendarFeature extends Feature {
    public final Setting.Bool showDate = add(new Setting.Bool("show_date", "Show SkyBlock Date & Time", true));
    public final Setting.Slider maxLines = add(new Setting.Slider("max_lines", "Max Event Lines", 6, 1, 10, 1));
    public final Setting.Bool remind = add(new Setting.Bool("remind", "Chat Reminder Before Events", false));
    public final Setting.Slider remindMin = add(new Setting.Slider("remind_min", "Remind This Many Minutes Before", 2, 1, 30, 1));
    public final Setting.Group events = add(new Setting.Group("events", "Which Events To Show"));
    public final Setting.Bool jacob = inEvents(new Setting.Bool("ev_jacob", "Jacob's Contest", true));
    public final Setting.Bool darkAuction = inEvents(new Setting.Bool("ev_dark_auction", "Dark Auction", true));
    public final Setting.Bool cult = inEvents(new Setting.Bool("ev_cult", "Cult of the Fallen Star", true));
    public final Setting.Bool spooky = inEvents(new Setting.Bool("ev_spooky", "Spooky Festival", true));
    public final Setting.Bool jerry = inEvents(new Setting.Bool("ev_jerry", "Season of Jerry", true));
    public final Setting.Bool newYear = inEvents(new Setting.Bool("ev_new_year", "New Year Celebration", true));
    public final Setting.Bool zoo = inEvents(new Setting.Bool("ev_zoo", "Traveling Zoo", true));
    public final Setting.Bool hoppity = inEvents(new Setting.Bool("ev_hoppity", "Hoppity's Hunt", true));
    public final Setting.Bool mayor = inEvents(new Setting.Bool("ev_mayor", "New Mayor", true));
    public final Setting.Bool interest = inEvents(new Setting.Bool("ev_interest", "Bank Interest", false));
    public final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 5, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public CalendarFeature() {
        super("skyblock_calendar", "SkyBlock Calendar",
                "SkyBlock date, and countdowns to Jacob's Contest, Dark Auction, Spooky Festival, Jerry, new mayor and more.",
                Category.EVENTS, "Calendar");
    }

    public boolean shows(String id) {
        return switch (id) {
            case "jacob" -> jacob.get();
            case "dark_auction" -> darkAuction.get();
            case "cult" -> cult.get();
            case "spooky" -> spooky.get();
            case "jerry" -> jerry.get();
            case "new_year" -> newYear.get();
            case "zoo" -> zoo.get();
            case "hoppity" -> hoppity.get();
            case "mayor" -> mayor.get();
            case "interest" -> interest.get();
            default -> true;
        };
    }

    private <S extends Setting<?>> S inEvents(S s) { s.setGroup(events); return add(s); }
    private <S extends Setting<?>> S inLayout(S s) { s.setGroup(layout); return add(s); }
}
