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

import vi.modid.client.gui.Ui.Kind;
import vi.modid.client.gui.Ui.Line;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every fishing pile in one place: pick an area/type (or all of them), session or all-time, and see each sea
 * creature's share and rate, bait used, trophies, treasure and loot. Opened from Fishing > Fishing Tracker.
 */
public class FishingStatsScreen extends Screen {
    private static final String ALL = "All areas";
    private static final int GOLD = 0xFFFFD54F, GREEN = 0xFF81C784;

    private static boolean showTotal;
    private static String selected; // bucket key or ALL; null = current bucket

    private final FishingFeature feature;
    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll;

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
        ui.begin();
        int pw = Math.min(width - 12, 560), ph = Math.min(height - 12, 380);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.title(g, "Fishing Stats", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);

        // session or all-time on the left, the area picker on the right
        int y = py + 23, x = left;
        for (boolean total : new boolean[] {false, true}) {
            String label = total ? "All-Time" : "Session";
            int w = ui.chipWidth(label);
            ui.chip(g, mx, my, x, y, w, label, showTotal == total, () -> { showTotal = total; scroll = 0; });
            x += w + Ui.GAP;
        }
        int next = ui.chipRight(g, mx, my, right, y, ">", () -> step(1));
        String key = current();
        int room = Math.max(1, next - x - ui.chipWidth("<") - 20);
        int keyW = Math.min(ui.width(key), room), keyX = next - 6 - keyW;
        ui.whole(g, key, keyX, ui.textY(y, Ui.CHIP_H), room, Ui.WHITE);
        ui.chipRight(g, mx, my, keyX - 6, y, "<", () -> step(-1));

        y += Ui.CHIP_H + 3;
        g.fill(left, y, right, y + 1, Ui.DIVIDER);
        int bottom = py + ph - 5 - ui.lineH();
        scroll = ui.table(g, mx, my, build(summary()), left, right, y + 4, bottom, scroll);
        ui.whole(g, "The arrows change the area. Scroll to see more.", left + 2, bottom + 3, right - left - 4, Ui.GRAY);
    }

    // ------------------------------------------------------------ content

    private List<Line> build(Summary sum) {
        List<Line> out = new ArrayList<>();
        FishingStats s = sum.stats();
        if (!s.started()) {
            out.add(text("Nothing tracked here yet" + (showTotal ? "." : " this session."), Ui.GRAY));
            out.add(text("Use < > to look at other areas, or switch Session / All-Time.", Ui.GRAY));
            return out;
        }
        long sc = s.creatureTotal();
        out.add(text(String.format(Locale.ROOT, "%s fishing  |  %,d casts  |  profit %s (%s)",
                Text.duration(s.activeMs), s.casts, Text.coins(sum.profit()), orDash(Text.rate(sum.profit(), s.activeMs, true))), Ui.WHITE));
        out.add(blank());

        // sea creatures
        out.add(head("Sea Creatures", "Caught", "Share", "Per hour", "1 per casts"));
        List<Map.Entry<String, Long>> cl = sorted(s.creatures);
        for (var e : cl) {
            SeaCreatureData.SeaCreature c = SeaCreatureData.byName(e.getKey());
            int color = c != null ? Text.rarityColor(c.rarity()) : Ui.WHITE;
            out.add(card(new String[]{e.getKey(), Text.count(e.getValue()), pct(e.getValue(), sc),
                    orDash(Text.rate(e.getValue(), s.activeMs, false)), s.casts > 0 ? String.format(Locale.ROOT, "%.1f", (double) s.casts / e.getValue()) : ""},
                    new int[]{color, Ui.WHITE, Ui.GRAY, Ui.GRAY, Ui.GRAY}));
        }
        if (cl.isEmpty()) out.add(text("(none yet)", Ui.GRAY));
        else {
            out.add(card(new String[]{"Total", Text.count(sc), s.casts > 0 ? pct(sc, s.casts) + " of casts" : "",
                    orDash(Text.rate(sc, s.activeMs, false)), s.doubleHooks > 0 ? s.doubleHooks + " double" : ""},
                    new int[]{Ui.WHITE, Ui.WHITE, Ui.GRAY, Ui.GRAY, Ui.GRAY}));
        }
        out.add(blank());

        // bait
        out.add(head("Bait", "Used", "Per hour", "Per creature", "Cost"));
        for (var e : sorted(s.bait)) {
            double cost = feature.baitPrice(e.getKey()) * e.getValue();
            out.add(card(new String[]{e.getKey(), Text.count(e.getValue()), orDash(Text.rate(e.getValue(), s.activeMs, false)),
                    sc > 0 ? String.format(Locale.ROOT, "%.2f", (double) e.getValue() / sc) : "", cost > 0 ? Text.coins(cost) : ""},
                    new int[]{Text.rarityColor(ItemPricer.tier(e.getKey())), Ui.WHITE, Ui.GRAY, Ui.GRAY, Ui.RED}));
        }
        if (s.bait.isEmpty()) out.add(text("(no bait used, keep bait in your last hotbar slot)", Ui.GRAY));
        out.add(blank());

        // trophies
        if (!s.trophies.isEmpty()) {
            out.add(head("Trophies", "Tier", "Caught", "Per hour", ""));
            for (var e : sorted(s.trophies)) {
                String[] k = e.getKey().split("\\|");
                out.add(card(new String[]{k[0], k.length > 1 ? k[1] : "", Text.count(e.getValue()), orDash(Text.rate(e.getValue(), s.activeMs, false)), ""},
                        new int[]{Ui.WHITE, tierColor(k.length > 1 ? k[1] : ""), Ui.WHITE, Ui.GRAY}));
            }
            out.add(blank());
        }

        // treasure
        if (s.treasureCatches > 0) {
            out.add(head("Treasure", "Times", "", "", ""));
            out.add(card(new String[]{"Coins", s.coins > 0 ? Text.coins(s.coins) : "", "", "", ""}, new int[]{GOLD, GOLD}));
            for (var e : sorted(s.treasure)) out.add(card(new String[]{e.getKey(), Text.count(e.getValue())}, new int[]{Ui.WHITE, Ui.WHITE}));
            for (String t : new String[]{"OUTSTANDING", "GREAT", "GOOD"}) {
                long n = s.treasureTiers.getOrDefault(t, 0L);
                if (n > 0) out.add(card(new String[]{Text.titleCase(t) + " catches", Text.count(n), pct(n, s.treasureCatches)}, new int[]{tierColor(t), Ui.WHITE, Ui.GRAY}));
            }
            out.add(blank());
        }

        // loot
        out.add(head("Loot", "Amount", "", "", "Value"));
        for (ItemLine l : sum.items()) {
            out.add(card(new String[]{l.name(), Text.count(l.count()), "", "", l.priced() ? Text.coins(l.value()) + (l.npc() ? " npc" : "") : "n/a"},
                    new int[]{Text.rarityColor(ItemPricer.tier(l.name())), Ui.WHITE, Ui.GRAY, Ui.GRAY, l.priced() ? GOLD : Ui.RED}));
        }
        if (sum.items().isEmpty()) out.add(text("(nothing yet)", Ui.GRAY));
        out.add(card(new String[]{"Profit", "", "", orDash(Text.rate(sum.profit(), s.activeMs, true)), Text.coins(sum.profit())}, new int[]{GREEN, GREEN, Ui.GRAY, Ui.GRAY, GREEN}));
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
            default -> Ui.WHITE;
        };
    }

    private static Line text(String s, int color) { return new Line(Kind.TEXT, new String[]{s}, new int[]{color}); }
    private static Line blank() { return new Line(Kind.BLANK, new String[0], new int[]{Ui.WHITE}); }
    private static Line card(String[] cells, int[] colors) { return new Line(Kind.CARD, cells, colors); }

    /** A section's name and its column headings. */
    private static Line head(String... cells) {
        return new Line(Kind.PLAIN, cells, new int[]{Ui.ACCENT, Ui.GRAY});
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
