package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.fishing.FishingFeature;
import vi.modid.fishing.FishingFeature.ItemLine;
import vi.modid.fishing.FishingFeature.Summary;
import vi.modid.fishing.FishingStats;
import vi.modid.fishing.SeaCreatureData;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every fishing pile in one place: pick an area/type (or all of them), session or all-time, and see each sea
 * creature's share and rate, bait used, trophies, treasure and loot. Opened from Fishing > Fishing Tracker.
 */
public class FishingStatsScreen extends Screen {
    private static final int BG = 0xF0101018, HEADER_BG = 0xFF181822, ROW_BG = 0xFF1E1E2A, ACCENT = 0xFF4FC3F7,
            WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, GOLD = 0xFFFFD54F, GREEN = 0xFF81C784, RED = 0xFFFF7070,
            BTN = 0xFF2E2E42, BTN_HOVER = 0xFF3A3A55, DIVIDER = 0xFF33334A;
    private static final int LINE_H = 12;
    private static final String ALL = "All areas";

    private static boolean showTotal;
    private static String selected; // bucket key or ALL; null = current bucket

    private final FishingFeature feature;
    private final Screen parent;
    private final List<Button> buttons = new ArrayList<>();
    private int scroll, contentHeight, viewHeight;

    private record Button(int x1, int y1, int x2, int y2, Runnable action) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    private record Line(String[] cells, int[] colors, int bg) {}

    public FishingStatsScreen(FishingFeature feature, Screen parent) {
        super(Component.literal("Fishing Stats"));
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(FishingFeature feature) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new FishingStatsScreen(feature, mc.gui.screen()));
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    private Map<String, FishingStats> piles() { return showTotal ? feature.tracker().totalAll() : feature.tracker().sessionAll(); }

    private List<String> keys() {
        List<String> k = new ArrayList<>();
        for (var e : piles().entrySet()) if (e.getValue().started()) k.add(e.getKey());
        k.sort(String::compareTo);
        k.add(ALL);
        return k;
    }

    private String current() {
        List<String> k = keys();
        if (selected == null || !k.contains(selected)) selected = k.contains(feature.tracker().bucket()) ? feature.tracker().bucket() : k.get(0);
        return selected;
    }

    private void step(int dir) {
        List<String> k = keys();
        int i = k.indexOf(current());
        selected = k.get(Math.floorMod(i + dir, k.size()));
        scroll = 0;
    }

    private Summary summary() {
        String key = current();
        if (!ALL.equals(key)) return feature.summarize(key, piles().getOrDefault(key, new FishingStats()));
        FishingStats sum = new FishingStats();
        for (FishingStats s : piles().values()) sum.addAll(s);
        return feature.summarize(ALL, sum);
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        buttons.clear();
        int pw = Math.min(width - 20, 520), ph = Math.min(height - 20, 340);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 26, HEADER_BG);
        g.text(font, "Fishing Stats", px + 10, py + 9, ACCENT);

        int bx = px + pw - 10;
        bx = button(g, mx, my, bx, py + 5, "Back", this::onClose);
        bx = button(g, mx, my, bx - 4, py + 5, showTotal ? "All-Time" : "Session", () -> { showTotal = !showTotal; scroll = 0; });
        bx = button(g, mx, my, bx - 4, py + 5, ">", () -> step(1));
        String key = current();
        int kw = font.width(key);
        g.text(font, key, bx - 6 - kw, py + 9, WHITE);
        button(g, mx, my, bx - 12 - kw, py + 5, "<", () -> step(-1));

        List<Line> lines = build(summary());
        int top = py + 32, bottom = py + ph - 6;
        viewHeight = bottom - top;
        contentHeight = lines.size() * LINE_H;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - viewHeight)));
        int right = px + pw - 14;
        int[] cols = {px + 12, right - 280, right - 200, right - 120, right - 50, right};

        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (Line l : lines) {
            if (y + LINE_H > top - LINE_H && y < bottom) {
                if (l.bg() != 0) g.fill(px + 6, y - 2, px + pw - 6, y + LINE_H - 2, l.bg());
                for (int i = 0; i < l.cells().length && i < cols.length; i++) {
                    String c = l.cells()[i];
                    if (c == null || c.isEmpty()) continue;
                    int x = i == 0 ? cols[0] : cols[i] - font.width(c);
                    g.text(font, c, x, y, l.colors()[Math.min(i, l.colors().length - 1)]);
                }
            }
            y += LINE_H;
        }
        g.disableScissor();
        if (contentHeight > viewHeight) {
            int barH = Math.max(12, viewHeight * viewHeight / contentHeight);
            int barY = top + (viewHeight - barH) * scroll / Math.max(1, contentHeight - viewHeight);
            g.fill(px + pw - 4, barY, px + pw - 2, barY + barH, DIVIDER);
        }
    }

    private int button(GuiGraphicsExtractor g, int mx, int my, int rightX, int y, String label, Runnable action) {
        int w = font.width(label) + 12, x1 = rightX - w;
        boolean hover = mx >= x1 && mx < rightX && my >= y && my < y + 16;
        g.fill(x1, y, rightX, y + 16, hover ? BTN_HOVER : BTN);
        g.text(font, label, x1 + 6, y + 4, WHITE);
        buttons.add(new Button(x1, y, rightX, y + 16, action));
        return x1;
    }

    // ------------------------------------------------------------ content

    private List<Line> build(Summary sum) {
        List<Line> out = new ArrayList<>();
        FishingStats s = sum.stats();
        if (!s.started()) {
            out.add(text("Nothing tracked here yet" + (showTotal ? "." : " this session."), GRAY));
            out.add(text("Use < > to look at other areas, or switch Session / All-Time.", GRAY));
            return out;
        }
        long sc = s.creatureTotal();
        out.add(text(String.format(Locale.ROOT, "%s fishing  |  %,d casts  |  profit %s (%s)",
                Text.duration(s.activeMs), s.casts, Text.coins(sum.profit()), orDash(Text.rate(sum.profit(), s.activeMs, true))), WHITE));
        out.add(blank());

        // sea creatures
        out.add(row(new String[]{"Sea Creatures", "Caught", "Share", "Per hour", "1 per casts"}, ACCENT, ROW_BG));
        List<Map.Entry<String, Long>> cl = sorted(s.creatures);
        for (var e : cl) {
            SeaCreatureData.SeaCreature c = SeaCreatureData.byName(e.getKey());
            int color = c != null ? Text.rarityColor(c.rarity()) : WHITE;
            out.add(new Line(new String[]{"  " + e.getKey(), Text.count(e.getValue()), pct(e.getValue(), sc),
                    orDash(Text.rate(e.getValue(), s.activeMs, false)), s.casts > 0 ? String.format(Locale.ROOT, "%.1f", (double) s.casts / e.getValue()) : ""},
                    new int[]{color, WHITE, GRAY, GRAY, GRAY}, 0));
        }
        if (cl.isEmpty()) out.add(text("  (none yet)", GRAY));
        else {
            out.add(new Line(new String[]{"  Total", Text.count(sc), s.casts > 0 ? pct(sc, s.casts) + " of casts" : "",
                    orDash(Text.rate(sc, s.activeMs, false)), s.doubleHooks > 0 ? s.doubleHooks + " double" : ""},
                    new int[]{WHITE, WHITE, GRAY, GRAY, GRAY}, 0));
        }
        out.add(blank());

        // bait
        out.add(row(new String[]{"Bait", "Used", "Per hour", "Per creature", "Cost"}, ACCENT, ROW_BG));
        for (var e : sorted(s.bait)) {
            double cost = feature.baitPrice(e.getKey()) * e.getValue();
            out.add(new Line(new String[]{"  " + e.getKey(), Text.count(e.getValue()), orDash(Text.rate(e.getValue(), s.activeMs, false)),
                    sc > 0 ? String.format(Locale.ROOT, "%.2f", (double) e.getValue() / sc) : "", cost > 0 ? Text.coins(cost) : ""},
                    new int[]{Text.rarityColor(ItemPricer.tier(e.getKey())), WHITE, GRAY, GRAY, RED}, 0));
        }
        if (s.bait.isEmpty()) out.add(text("  (no bait used - keep bait in your last hotbar slot)", GRAY));
        out.add(blank());

        // trophies
        if (!s.trophies.isEmpty()) {
            out.add(row(new String[]{"Trophies", "Tier", "Caught", "Per hour", ""}, ACCENT, ROW_BG));
            for (var e : sorted(s.trophies)) {
                String[] k = e.getKey().split("\\|");
                out.add(new Line(new String[]{"  " + k[0], k.length > 1 ? k[1] : "", Text.count(e.getValue()), orDash(Text.rate(e.getValue(), s.activeMs, false)), ""},
                        new int[]{WHITE, tierColor(k.length > 1 ? k[1] : ""), WHITE, GRAY}, 0));
            }
            out.add(blank());
        }

        // treasure
        if (s.treasureCatches > 0) {
            out.add(row(new String[]{"Treasure", "Times", "", "", ""}, ACCENT, ROW_BG));
            out.add(new Line(new String[]{"  Coins", s.coins > 0 ? Text.coins(s.coins) : "", "", "", ""}, new int[]{GOLD, GOLD}, 0));
            for (var e : sorted(s.treasure)) out.add(new Line(new String[]{"  " + e.getKey(), Text.count(e.getValue())}, new int[]{WHITE, WHITE}, 0));
            for (String t : new String[]{"OUTSTANDING", "GREAT", "GOOD"}) {
                long n = s.treasureTiers.getOrDefault(t, 0L);
                if (n > 0) out.add(new Line(new String[]{"  " + Text.titleCase(t) + " catches", Text.count(n), pct(n, s.treasureCatches)}, new int[]{tierColor(t), WHITE, GRAY}, 0));
            }
            out.add(blank());
        }

        // loot
        out.add(row(new String[]{"Loot", "Amount", "", "", "Value"}, ACCENT, ROW_BG));
        for (ItemLine l : sum.items()) {
            out.add(new Line(new String[]{"  " + l.name(), Text.count(l.count()), "", "", l.priced() ? Text.coins(l.value()) + (l.npc() ? " npc" : "") : "n/a"},
                    new int[]{Text.rarityColor(ItemPricer.tier(l.name())), WHITE, GRAY, GRAY, l.priced() ? GOLD : RED}, 0));
        }
        if (sum.items().isEmpty()) out.add(text("  (nothing yet)", GRAY));
        out.add(new Line(new String[]{"  Profit", "", "", orDash(Text.rate(sum.profit(), s.activeMs, true)), Text.coins(sum.profit())}, new int[]{GREEN, GREEN, GRAY, GRAY, GREEN}, 0));
        return out;
    }

    private static List<Map.Entry<String, Long>> sorted(Map<String, Long> m) {
        List<Map.Entry<String, Long>> l = new ArrayList<>(m.entrySet());
        l.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        return l;
    }

    private static String pct(long part, long whole) { return whole <= 0 ? "" : String.format(Locale.ROOT, "%.1f%%", 100.0 * part / whole); }
    private static String orDash(String s) { return s.isEmpty() ? "-" : s; }

    private static int tierColor(String t) {
        return switch (t) {
            case "DIAMOND", "OUTSTANDING" -> 0xFF55FFFF;
            case "GOLD", "GREAT" -> 0xFFFFAA00;
            case "SILVER" -> 0xFFC0C0C0;
            case "BRONZE" -> 0xFFCD7F32;
            case "GOOD" -> 0xFF55FF55;
            default -> WHITE;
        };
    }

    private static Line text(String s, int color) { return new Line(new String[]{s}, new int[]{color}, 0); }
    private static Line blank() { return new Line(new String[0], new int[]{WHITE}, 0); }
    private static Line row(String[] cells, int color, int bg) { return new Line(cells, new int[]{color}, bg); }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Button b : buttons) if (b.contains(event.x(), event.y())) { b.action().run(); return true; }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
