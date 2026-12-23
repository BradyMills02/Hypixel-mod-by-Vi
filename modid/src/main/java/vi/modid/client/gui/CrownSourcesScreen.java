package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.diana.DianaTracker;
import vi.modid.diana.DianaTrackerFeature;
import vi.modid.diana.DianaTrackerFeature.CrownLine;
import vi.modid.diana.DianaTrackerFeature.Summary;

import vi.modid.client.gui.Ui.Kind;
import vi.modid.client.gui.Ui.Line;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static vi.modid.diana.DianaTrackerFeature.coins;
import static vi.modid.diana.DianaTrackerFeature.duration;

/**
 * Where your Crown of Avarice coins came from, per crown, for the session or the mayor term.
 * Opened from Events > Diana > Diana Tracker > Crown Coin Sources. Esc goes back to where you came from.
 */
public class CrownSourcesScreen extends Screen {
    private static final int GOLD = 0xFFFFD54F;

    private static boolean showTerm; // remembered between openings

    private final DianaTrackerFeature feature;
    private final Screen parent;
    private final Ui ui = new Ui();
    private int scroll;

    public CrownSourcesScreen(DianaTrackerFeature feature, Screen parent) {
        super(Component.literal("Crown Coin Sources"));
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(DianaTrackerFeature feature) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new CrownSourcesScreen(feature, mc.gui.screen()));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() { Minecraft.getInstance().setScreenAndShow(parent); }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();

        int pw = Math.min(width - 12, 500), ph = Math.min(height - 12, 360);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD;
        ui.title(g, "Crown of Avarice Coin Sources", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);

        int y = py + 23, x = left;
        for (boolean term : new boolean[] {false, true}) {
            String label = term ? "Mayor Term" : "Session";
            int w = ui.chipWidth(label);
            ui.chip(g, mx, my, x, y, w, label, showTerm == term, () -> { showTerm = term; scroll = 0; });
            x += w + Ui.GAP;
        }
        y += Ui.CHIP_H + 3;
        g.fill(left, y, right, y + 1, Ui.DIVIDER);

        Summary s = showTerm ? feature.termSummary() : feature.sessionSummary();
        int bottom = py + ph - 5 - 2 * ui.lineH();
        scroll = ui.table(g, mx, my, build(s), left, right, y + 4, bottom, scroll);
        ui.whole(g, "Treasure Burrows = crown gains within 5s of a \"Wow! You dug out X coins!\" line.",
                left + 2, bottom + 3, right - left - 4, Ui.GRAY);
        ui.whole(g, "Everything else the crown eats counts as Mob Kills & Other.",
                left + 2, bottom + 3 + ui.lineH(), right - left - 4, Ui.GRAY);
    }

    // ------------------------------------------------------------ content

    private List<Line> build(Summary s) {
        List<Line> out = new ArrayList<>();
        List<CrownLine> crowns = s.crowns().stream().filter(c -> c.gained() > 0 || c.equipped()).toList();
        if (!s.started() || crowns.isEmpty()) {
            out.add(text("No crown coins tracked yet for this " + (showTerm ? "mayor term." : "session."), Ui.GRAY));
            out.add(text("Wear a Crown of Avarice and dig some burrows.", Ui.GRAY));
            return out;
        }
        boolean multi = crowns.size() > 1;

        out.add(text(String.format(Locale.ROOT, "%s  |  %s active  |  %s from crowns  (%s/h)",
                s.label(), duration(s.activeMs()), coins(s.crownCoins()), coins(s.perHour(s.crownCoins()))), Ui.WHITE));
        out.add(blank());

        if (multi) {
            Map<String, Long> all = new LinkedHashMap<>(), allCounts = new LinkedHashMap<>();
            for (CrownLine c : crowns) {
                c.sources().forEach((k, v) -> all.merge(k, v, Long::sum));
                c.sourceCounts().forEach((k, v) -> allCounts.merge(k, v, Long::sum));
            }
            out.add(line(Kind.STRONG, Ui.ACCENT, "All crowns", "", "+" + coins(s.crownCoins()), "", ""));
            sourceTable(out, all, allCounts, s.crownCoins());
            out.add(blank());
        }

        for (CrownLine c : crowns) {
            int color = !multi ? Ui.WHITE : c.equipped() ? Ui.GREEN : Ui.RED;
            String name = c.label() + (c.equipped() ? "  (wearing)" : "");
            String total = c.total() >= 0
                    ? (c.total() >= DianaTracker.CROWN_MAX ? "MAXED" : coins(c.total()) + " / 1B") : "";
            out.add(line(Kind.STRONG, color, name, total, "+" + coins(c.gained()), "", ""));
            out.add(line(Kind.PLAIN, Ui.GRAY, "Worn " + duration(c.wornMs()),
                    "", c.wornMs() >= 60_000 ? coins(c.perHour()) + "/h" : "", "", ""));
            sourceTable(out, c.sources(), c.sourceCounts(), c.gained());
            out.add(blank());
        }

        return out;
    }

    private void sourceTable(List<Line> out, Map<String, Long> sources, Map<String, Long> counts, long total) {
        out.add(line(Kind.PLAIN, Ui.GRAY, "Source", "Times", "Coins", "Avg", "Share"));
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(sources.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        for (var e : sorted) {
            long n = counts.getOrDefault(e.getKey(), 0L);
            String avg = n > 0 ? coins((double) e.getValue() / n) : "";
            String share = total > 0 ? String.format(Locale.ROOT, "%.1f%%", 100.0 * e.getValue() / total) : "";
            out.add(new Line(Kind.CARD, new String[]{e.getKey(), String.format(Locale.ROOT, "%,d", n),
                    coins(e.getValue()), avg, share}, new int[]{Ui.WHITE, Ui.GRAY, GOLD, Ui.GRAY, Ui.WHITE}));
        }
        if (sorted.isEmpty()) out.add(text("(nothing yet)", Ui.GRAY));
    }

    private static Line text(String s, int color) { return new Line(Kind.TEXT, new String[]{s}, new int[]{color}); }
    private static Line blank() { return new Line(Kind.BLANK, new String[0], new int[]{Ui.WHITE}); }
    private static Line line(Kind kind, int color, String... cells) { return new Line(kind, cells, new int[]{color}); }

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
