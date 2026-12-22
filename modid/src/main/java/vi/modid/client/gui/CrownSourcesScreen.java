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
    private static final int BG = 0xF0101018, HEADER_BG = 0xFF181822, ROW_BG = 0xFF1E1E2A, ACCENT = 0xFF4FC3F7,
            WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, GOLD = 0xFFFFD54F, GREEN = 0xFF81C784, RED = 0xFFFF7070,
            BTN = 0xFF2E2E42, BTN_HOVER = 0xFF3A3A55, DIVIDER = 0xFF33334A;
    private static final int LINE_H = 12;

    private static boolean showTerm; // remembered between openings

    private final DianaTrackerFeature feature;
    private final Screen parent;
    private final List<Button> buttons = new ArrayList<>();
    private int scroll, contentHeight, viewHeight;

    private record Button(int x1, int y1, int x2, int y2, String label, Runnable action) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    /** One line of the panel: text pieces at fixed columns, or a plain line. */
    private record Line(String[] cells, int[] colors, int bg) {}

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
        buttons.clear();

        int pw = Math.min(width - 20, 460), ph = Math.min(height - 20, 320);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 26, HEADER_BG);
        g.text(font, "Crown of Avarice - Coin Sources", px + 10, py + 9, ACCENT);

        // header buttons
        int bx = px + pw - 10;
        bx = button(g, mx, my, bx, py + 5, "Back", this::onClose);
        button(g, mx, my, bx - 4, py + 5, showTerm ? "Mayor Term" : "Session", () -> { showTerm = !showTerm; scroll = 0; });

        Summary s = showTerm ? feature.termSummary() : feature.sessionSummary();
        List<Line> lines = build(s);

        int top = py + 32, bottom = py + ph - 6;
        viewHeight = bottom - top;
        contentHeight = lines.size() * LINE_H;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - viewHeight)));

        int[] cols = columns(px, pw);
        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (Line l : lines) {
            if (y + LINE_H > top - LINE_H && y < bottom) {
                if (l.bg() != 0) g.fill(px + 6, y - 2, px + pw - 6, y + LINE_H - 2, l.bg());
                for (int i = 0; i < l.cells().length; i++) {
                    String c = l.cells()[i];
                    if (c == null || c.isEmpty()) continue;
                    int x = i == 0 ? cols[0] : cols[i] - font.width(c); // first column left, others right-aligned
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

    /** Column anchors: name (left), then right edges of Times, Coins, Avg, Share. */
    private static int[] columns(int px, int pw) {
        int right = px + pw - 12;
        return new int[]{px + 12, right - 210, right - 140, right - 60, right};
    }

    private int button(GuiGraphicsExtractor g, int mx, int my, int rightX, int y, String label, Runnable action) {
        int w = font.width(label) + 12, x1 = rightX - w;
        boolean hover = mx >= x1 && mx < rightX && my >= y && my < y + 16;
        g.fill(x1, y, rightX, y + 16, hover ? BTN_HOVER : BTN);
        g.text(font, label, x1 + 6, y + 4, WHITE);
        buttons.add(new Button(x1, y, rightX, y + 16, label, action));
        return x1;
    }

    // ------------------------------------------------------------ content

    private List<Line> build(Summary s) {
        List<Line> out = new ArrayList<>();
        List<CrownLine> crowns = s.crowns().stream().filter(c -> c.gained() > 0 || c.equipped()).toList();
        if (!s.started() || crowns.isEmpty()) {
            out.add(text("No crown coins tracked yet for this " + (showTerm ? "mayor term." : "session."), GRAY));
            out.add(text("Wear a Crown of Avarice and dig some burrows.", GRAY));
            return out;
        }
        boolean multi = crowns.size() > 1;

        out.add(text(String.format(Locale.ROOT, "%s  |  %s active  |  %s from crowns  (%s/h)",
                s.label(), duration(s.activeMs()), coins(s.crownCoins()), coins(s.perHour(s.crownCoins()))), WHITE));
        out.add(blank());

        if (multi) {
            Map<String, Long> all = new LinkedHashMap<>(), allCounts = new LinkedHashMap<>();
            for (CrownLine c : crowns) {
                c.sources().forEach((k, v) -> all.merge(k, v, Long::sum));
                c.sourceCounts().forEach((k, v) -> allCounts.merge(k, v, Long::sum));
            }
            out.add(row(new String[]{"All crowns", "", "+" + coins(s.crownCoins()), "", ""}, ACCENT, ROW_BG));
            sourceTable(out, all, allCounts, s.crownCoins());
            out.add(blank());
        }

        for (CrownLine c : crowns) {
            int color = !multi ? WHITE : c.equipped() ? GREEN : RED;
            String name = c.label() + (c.equipped() ? "  (wearing)" : "");
            String total = c.total() >= 0
                    ? (c.total() >= DianaTracker.CROWN_MAX ? "MAXED" : coins(c.total()) + " / 1B") : "";
            out.add(row(new String[]{name, total, "+" + coins(c.gained()), "", ""}, color, ROW_BG));
            out.add(row(new String[]{"  worn " + duration(c.wornMs()),
                    "", c.wornMs() >= 60_000 ? coins(c.perHour()) + "/h" : "", "", ""}, GRAY, 0));
            sourceTable(out, c.sources(), c.sourceCounts(), c.gained());
            out.add(blank());
        }

        out.add(text("Treasure Burrows = crown gains within 5s of a \"Wow! You dug out X coins!\" line.", GRAY));
        out.add(text("Everything else the crown eats counts as Mob Kills & Other.", GRAY));
        return out;
    }

    private void sourceTable(List<Line> out, Map<String, Long> sources, Map<String, Long> counts, long total) {
        out.add(row(new String[]{"  Source", "Times", "Coins", "Avg", "Share"}, GRAY, 0));
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(sources.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        for (var e : sorted) {
            long n = counts.getOrDefault(e.getKey(), 0L);
            String avg = n > 0 ? coins((double) e.getValue() / n) : "";
            String share = total > 0 ? String.format(Locale.ROOT, "%.1f%%", 100.0 * e.getValue() / total) : "";
            out.add(new Line(new String[]{"  " + e.getKey(), String.format(Locale.ROOT, "%,d", n),
                    coins(e.getValue()), avg, share}, new int[]{WHITE, GRAY, GOLD, GRAY, WHITE}, 0));
        }
        if (sorted.isEmpty()) out.add(text("  (nothing yet)", GRAY));
    }

    private static Line text(String s, int color) { return new Line(new String[]{s}, new int[]{color}, 0); }
    private static Line blank() { return new Line(new String[0], new int[]{WHITE}, 0); }
    private static Line row(String[] cells, int color, int bg) { return new Line(cells, new int[]{color}, bg); }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            for (Button b : buttons) {
                if (b.contains(event.x(), event.y())) { b.action().run(); return true; }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
