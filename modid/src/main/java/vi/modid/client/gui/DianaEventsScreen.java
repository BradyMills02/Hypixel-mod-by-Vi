package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.gui.Ui.Kind;
import vi.modid.client.gui.Ui.Line;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.diana.DianaTrackerFeature.ItemLine;
import vi.modid.diana.DianaTrackerFeature.MobLine;
import vi.modid.diana.DianaTrackerFeature.PastEvent;
import vi.modid.diana.DianaTrackerFeature.Summary;
import vi.modid.diana.DianaTrackerFeature.TreasureLine;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static vi.modid.diana.DianaTrackerFeature.coins;
import static vi.modid.diana.DianaTrackerFeature.duration;

/**
 * Every Diana event (mayor term) you have numbers for. Click one for its loot, mobs and treasures.
 * Opened from Events > Diana > Diana Tracker > Past Diana Events. Also where the SBO import shows its result.
 */
public class DianaEventsScreen extends Screen {
    private static final int GOLD = 0xFFFFD54F;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private final DianaTrackerFeature feature;
    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll, listScroll;
    private int year; // the event that is open, 0 = the list
    private String result = "";

    private DianaEventsScreen(DianaTrackerFeature feature, Screen parent) {
        super(Component.literal("Past Diana Events"));
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(DianaTrackerFeature feature, boolean importSbo) {
        Minecraft mc = Minecraft.getInstance();
        DianaEventsScreen s = new DianaEventsScreen(feature, mc.gui.screen());
        if (importSbo) s.importSbo();
        mc.setScreenAndShow(s);
    }

    private void importSbo() {
        result = feature.importSbo(Minecraft.getInstance().getUser().getProfileId().toString());
    }

    @Override public boolean isPauseScreen() { return false; }

    /** Esc goes from an event to the list, and from the list to where you came from. */
    @Override public void onClose() {
        if (year != 0) show(0);
        else Minecraft.getInstance().setScreenAndShow(parent);
    }

    private void show(int year) {
        if (this.year == 0) listScroll = scroll;
        this.year = year;
        scroll = year == 0 ? listScroll : 0;
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();

        int pw = Math.min(width - 12, 500), ph = Math.min(height - 12, 360);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD, top = py + 23;

        List<PastEvent> events = feature.pastEvents();
        PastEvent open = events.stream().filter(e -> e.year() == year).findFirst().orElse(null);
        ui.title(g, open == null ? "Past Diana Events" : "Diana " + open.summary().label(), left + 2, py + 9);
        int x = ui.chipRight(g, mx, my, right, py + 5, open == null ? "Back" : "All Events", this::onClose);
        if (open == null) ui.chipRight(g, mx, my, x - Ui.GAP, py + 5, "Import from SBO", this::importSbo);
        g.fill(left, top, right, top + 1, Ui.DIVIDER);
        top += 4;

        int bottom = py + ph - 5 - (result.isEmpty() || open != null ? 1 : 2) * ui.lineH();
        if (open != null) {
            scroll = ui.table(g, mx, my, details(open), left, right, top, bottom, scroll);
        } else {
            scroll = ui.table(g, mx, my, list(events), left, right, top, bottom, scroll);
            // the header and every event are one row high each
            int rowH = ui.lineH() + 5;
            ui.clip(top, bottom);
            for (int i = 0; i < events.size(); i++) {
                int id = events.get(i).year();
                ui.clickable(left, top - scroll + (i + 1) * rowH, right - left - 7, rowH - 2, () -> show(id));
            }
            ui.unclip();
        }
        if (open == null && !result.isEmpty()) {
            ui.whole(g, result, left + 2, bottom + 3, right - left - 4, Ui.GREEN);
            bottom += ui.lineH();
        }
        ui.whole(g, (open == null ? "Click an event to see its drops and mobs. " : "") + (feature.pricesLoaded() ? "Drops are valued at today's prices." : feature.priceStatus()),
                left + 2, bottom + 3, right - left - 4, Ui.GRAY);
    }

    // ------------------------------------------------------------ content

    private static List<Line> list(List<PastEvent> events) {
        List<Line> out = new ArrayList<>();
        if (events.isEmpty()) {
            out.add(text("No Diana events yet. Dig some burrows, or import them from SBO if you use it.", Ui.GRAY));
            return out;
        }
        out.add(line(Kind.PLAIN, Ui.GRAY, "Event", "Dates", "Burrows", "Time", "Profit", "Per Hour"));
        for (PastEvent e : events) {
            Summary s = e.summary();
            out.add(new Line(Kind.CARD, new String[]{s.label() + (e.current() ? " (now)" : ""), dates(e), count(s.burrows()),
                    hours(s.activeMs()), coins(s.profit()), rate(s, s.profit(), true)},
                    new int[]{e.current() ? Ui.GREEN : Ui.WHITE, Ui.GRAY, Ui.WHITE, Ui.WHITE, GOLD, Ui.GRAY}));
        }
        return out;
    }

    private List<Line> details(PastEvent e) {
        Summary s = e.summary();
        List<Line> out = new ArrayList<>();
        out.add(text(dates(e) + (e.current() ? " (now)" : "") + "  |  Counted by " + e.source(), Ui.GRAY));
        out.add(blank());
        out.add(line(Kind.STRONG, Ui.ACCENT, "Totals", "", "Per Hour", ""));
        out.add(row("Time", Ui.WHITE, duration(s.activeMs()), "", ""));
        out.add(row("Burrows", Ui.WHITE, count(s.burrows()), rate(s, s.burrows(), false), ""));
        out.add(row("Mobs", Ui.WHITE, count(s.mobsDug()), rate(s, s.mobsDug(), false), ""));
        if (s.burrowCoins() > 0) out.add(row("Treasure Coins", Ui.WHITE, coins(s.burrowCoins()), rate(s, s.burrowCoins(), true), ""));
        if (s.bonusCoins() > 0) out.add(row("Scavenger + Fish Coins", Ui.WHITE, coins(s.bonusCoins()), rate(s, s.bonusCoins(), true), ""));
        if (s.crownCoins() > 0) out.add(row("Crown of Avarice", Ui.WHITE, coins(s.crownCoins()), rate(s, s.crownCoins(), true), ""));
        out.add(row("Profit", Ui.GREEN, coins(s.profit()), rate(s, s.profit(), true), ""));
        if (s.burrows() > 0) out.add(row("Profit per Burrow", Ui.GREEN, coins(s.profit() / s.burrows()), "", ""));

        if (!s.items().isEmpty()) {
            out.add(blank());
            out.add(line(Kind.STRONG, Ui.ACCENT, "Drops", "Count", "Per Mob", "Worth"));
            for (ItemLine l : s.items()) {
                out.add(row(l.name(), feature.rarityColor(l.name()), count(l.count()), l.chance() >= 0 ? percent(l.chance()) : "",
                        l.priced() ? coins(l.value()) : "n/a"));
            }
        }
        if (!s.mobs().isEmpty()) {
            out.add(blank());
            out.add(line(Kind.STRONG, Ui.ACCENT, "Mobs", "Count", "Share", ""));
            for (MobLine m : s.mobs()) out.add(row(m.name(), Ui.WHITE, count(m.count()), percent(m.share()), ""));
        }
        if (s.treasures().total() > 0) {
            out.add(blank());
            out.add(line(Kind.STRONG, Ui.ACCENT, "Treasures", "Count", "Share", "Worth"));
            for (TreasureLine t : s.treasures().lines()) {
                out.add(row(t.name(), Ui.WHITE, count(t.count()), percent(t.share()), t.priced() ? coins(t.value()) : "n/a"));
            }
            out.add(text("Treasures are only what Mod by Vi saw itself; SBO doesn't list them.", Ui.GRAY));
        }
        return out;
    }

    private static Line row(String name, int color, String a, String b, String c) {
        return new Line(Kind.CARD, new String[]{name, a, b, c}, new int[]{color, Ui.WHITE, Ui.GRAY, GOLD});
    }

    private static Line text(String s, int color) { return new Line(Kind.TEXT, new String[]{s}, new int[]{color}); }
    private static Line blank() { return new Line(Kind.BLANK, new String[0], new int[]{Ui.WHITE}); }
    private static Line line(Kind kind, int color, String... cells) { return new Line(kind, cells, new int[]{color}); }

    /** "Dec 9 to Dec 14", with the year in front once it isn't this one. */
    private static String dates(PastEvent e) {
        var start = Instant.ofEpochMilli(e.startMs()).atZone(ZoneId.systemDefault());
        var end = Instant.ofEpochMilli(e.endMs()).atZone(ZoneId.systemDefault());
        String year = start.getYear() == java.time.LocalDate.now().getYear() ? "" : start.getYear() + ", ";
        return year + DAY.format(start) + " to " + DAY.format(end);
    }

    private static String hours(long ms) { return ms / 3_600_000 + "h " + ms / 60_000 % 60 + "m"; }

    private static String count(long n) { return String.format(Locale.ROOT, "%,d", n); }

    private static String percent(double share) { return String.format(Locale.ROOT, share < 0.01 ? "%.2f%%" : "%.1f%%", share * 100); }

    private static String rate(Summary s, double amount, boolean money) {
        if (s.activeMs() < 60_000) return "";
        return (money ? coins(s.perHour(amount)) : count(Math.round(s.perHour(amount)))) + "/h";
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
