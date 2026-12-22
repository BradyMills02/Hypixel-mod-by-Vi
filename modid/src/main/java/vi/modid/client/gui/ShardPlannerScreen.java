package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import vi.modid.client.HuntingClient;
import vi.modid.core.ConfigManager;
import vi.modid.hunting.FusionSolver;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardOwnership;
import vi.modid.hunting.ShardPlannerFeature;
import vi.modid.mining.BazaarPrices;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hunting > Shard Planner.
 *  - Max Next: every attribute you haven't maxed, sorted by what it costs (coins or hunting hours) to max it
 *    or to reach its next level, using the cheapest of buying/hunting/fusing for each shard.
 *  - Fusion Only: shards you can't hunt, with the cheapest fusion route.
 * Click a row to see the full fusion tree. Type to search. Esc goes back.
 */
public class ShardPlannerScreen extends Screen {
    private static final int BG = 0xF0101018, HEADER_BG = 0xFF181822, ROW_BG = 0xFF1E1E2A, ROW_HOVER = 0xFF262636,
            ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, GOLD = 0xFFFFD54F, GREEN = 0xFF81C784,
            RED = 0xFFFF7070, BTN = 0xFF2E2E42, BTN_HOVER = 0xFF3A3A55, DIVIDER = 0xFF33334A, TREE_BG = 0xFF15151F;
    private static final int LINE_H = 12;

    private enum Tab { MAX_NEXT("Max Next"), FUSION_ONLY("Fusion Only");
        final String label;
        Tab(String l) { label = l; }
    }

    // remembered between openings
    private static Tab tab = Tab.MAX_NEXT;
    private static boolean toNextLevel = false;
    private static boolean startedOnly = false;
    private static String search = "";
    private static final Set<String> expanded = new HashSet<>();

    private static FusionSolver solver;
    private static String solverKey = "";

    private final ShardPlannerFeature feature;
    private final Screen parent;
    private final List<Button> buttons = new ArrayList<>();
    private final List<Row> rowHits = new ArrayList<>();
    private int scroll, contentHeight, viewHeight, top, bottom;
    private boolean typing;
    private int boxX1, boxY1, boxX2, boxY2;

    private record Button(int x1, int y1, int x2, int y2, Runnable action) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }

    private record Row(int y1, int y2, String shardId) {}

    /** One drawn line: cells at the column anchors (first left-aligned, rest right-aligned), or indented text. */
    private record Line(String[] cells, int[] colors, int bg, String clickId, int indent) {}

    public ShardPlannerScreen(ShardPlannerFeature feature, Screen parent) {
        super(Component.literal("Shard Planner"));
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(ShardPlannerFeature feature) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ShardPlannerScreen(feature, mc.gui.screen()));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void onClose() {
        ConfigManager.save();
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    // ------------------------------------------------------------ solver

    private FusionSolver solver() {
        BazaarPrices bz = HuntingClient.BAZAAR;
        bz.tick();
        FusionSolver.Mode mode = feature.mode();
        boolean instant = feature.instantBuy();
        String key = mode + "|" + instant + "|" + ShardData.version() + "|" + bz.lastOk();
        if (solver == null || !key.equals(solverKey)) {
            solver = new FusionSolver(ShardData.get(), mode, s -> {
                if (mode == FusionSolver.Mode.TIME) return s.rate() > 0 ? 1.0 / s.rate() : Double.POSITIVE_INFINITY;
                double p = instant ? bz.instantBuy(s.bazaarId) : bz.buyOrder(s.bazaarId);
                return p > 0 ? p : Double.POSITIVE_INFINITY;
            });
            solverKey = key;
        }
        return solver;
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        buttons.clear();
        rowHits.clear();

        int pw = Math.min(width - 20, 560), ph = Math.min(height - 20, 340);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        g.fill(px, py, px + pw, py + ph, BG);
        g.fill(px, py, px + pw, py + 26, HEADER_BG);
        g.text(font, "Shard Planner", px + 10, py + 9, ACCENT);

        // header buttons, right to left
        int bx = px + pw - 8;
        bx = button(g, mx, my, bx, py + 5, "Back", this::onClose) - 4;
        bx = button(g, mx, my, bx, py + 5, feature.mode() == FusionSolver.Mode.COINS ? "By: Coins" : "By: Hunting Time",
                () -> { feature.planBy.cycle(); ConfigManager.save(); }) - 4;
        for (int i = Tab.values().length - 1; i >= 0; i--) {
            Tab t = Tab.values()[i];
            bx = tabButton(g, mx, my, bx, py + 5, t.label, t == tab, () -> { tab = t; scroll = 0; }) - 2;
        }

        // second bar: search + filters
        int sy = py + 30;
        boxX1 = px + 8;
        boxY1 = sy - 1;
        boxX2 = px + 170;
        boxY2 = sy + 14;
        TextBox.draw(g, font, boxX1, boxY1, boxX2, boxY2, search, "type to search...", typing, mx, my);
        int fx = px + pw - 8;
        if (tab == Tab.MAX_NEXT) {
            fx = button(g, mx, my, fx, sy - 1, toNextLevel ? "Sort: Next Level" : "Sort: To Max",
                    () -> toNextLevel = !toNextLevel) - 4;
            fx = button(g, mx, my, fx, sy - 1, startedOnly ? "Started Only" : "All Attributes",
                    () -> startedOnly = !startedOnly) - 4;
        }
        if (feature.mode() == FusionSolver.Mode.COINS) {
            button(g, mx, my, fx, sy - 1, feature.instantBuy() ? "Instant Buy" : "Buy Order",
                    () -> { feature.buyPrice.cycle(); ConfigManager.save(); });
        }

        FusionSolver sv = solver();
        List<Line> lines = new ArrayList<>();
        status(lines);
        if (tab == Tab.MAX_NEXT) buildMaxNext(lines, sv); else buildFusionOnly(lines, sv);

        top = py + 48;
        bottom = py + ph - 6;
        viewHeight = bottom - top;
        contentHeight = lines.size() * LINE_H;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentHeight - viewHeight)));

        int[] cols = columns(px, pw);
        g.enableScissor(px, top, px + pw, bottom);
        int y = top - scroll;
        for (Line l : lines) {
            if (y + LINE_H > top - LINE_H && y < bottom) {
                boolean hover = l.clickId() != null && mx >= px + 6 && mx < px + pw - 6 && my >= y - 2 && my < y + LINE_H - 2
                        && my >= top && my < bottom;
                int bg = hover ? ROW_HOVER : l.bg();
                if (bg != 0) g.fill(px + 6, y - 2, px + pw - 6, y + LINE_H - 2, bg);
                for (int i = 0; i < l.cells().length; i++) {
                    String c = l.cells()[i];
                    if (c == null || c.isEmpty()) continue;
                    int color = l.colors()[Math.min(i, l.colors().length - 1)];
                    int x = i == 0 ? cols[0] + l.indent() : cols[i] - font.width(c);
                    g.text(font, c, x, y, color);
                }
                if (l.clickId() != null) rowHits.add(new Row(y - 2, y + LINE_H - 2, l.clickId()));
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

    /** Column anchors: name (left), then right edges of 6 number columns. */
    private static int[] columns(int px, int pw) {
        int r = px + pw - 12;
        return new int[]{px + 12, r - 330, r - 290, r - 250, r - 195, r - 135, r};
    }

    private void status(List<Line> out) {
        ShardData data = ShardData.get();
        if (!data.loaded()) { out.add(text(ShardData.status(), RED)); return; }
        if (feature.mode() == FusionSolver.Mode.COINS && !HuntingClient.BAZAAR.isLoaded()) {
            out.add(text(HuntingClient.BAZAAR.status(), RED));
        }
        if (!ShardOwnership.anyKnown()) {
            out.add(text("Open /huntingbox (and page through it) so I know your shard counts - until then everything shows as 0.", GOLD));
        }
        if (feature.mode() == FusionSolver.Mode.TIME) {
            out.add(text("Hunting times use SkyShards' rates (max gear). Put your own in config/skyhub_hunting/my_rates.json.", GRAY));
        }
    }

    private boolean matches(ShardData.Shard s) {
        if (search.isEmpty()) return true;
        String q = search.toLowerCase(Locale.ROOT);
        return s.name.toLowerCase(Locale.ROOT).contains(q) || s.ability.toLowerCase(Locale.ROOT).contains(q)
                || s.id.equalsIgnoreCase(q) || s.family.toLowerCase(Locale.ROOT).contains(q)
                || s.skill.toLowerCase(Locale.ROOT).contains(q);
    }

    private void buildMaxNext(List<Line> out, FusionSolver sv) {
        record Entry(ShardData.Shard s, int have, int need, double each, double total) {}
        List<Entry> entries = new ArrayList<>();
        for (ShardData.Shard s : ShardData.get().shards()) {
            if (s.bazaarId.equals("SHARD_CHAMELEON") || !matches(s)) continue; // Chameleon can't be syphoned
            int have = ShardOwnership.have(s.id);
            if (startedOnly && have == 0) continue;
            int max = s.rarity.maxShards();
            if (have >= max) continue;
            int lvl = s.rarity.levelFor(have);
            int need = toNextLevel ? s.rarity.shardsForLevel(lvl + 1) - have : max - have;
            double each = sv.unitCost(s);
            entries.add(new Entry(s, have, need, each, each * need));
        }
        entries.sort(Comparator.comparingDouble(Entry::total));

        out.add(row(new String[]{"Attribute (shard)", "Lvl", "Have", toNextLevel ? "Next" : "Need", "Each",
                toNextLevel ? "To Next Lvl" : "To Max", "How"}, GRAY, 0, null));
        int shown = 0;
        for (Entry e : entries) {
            ShardData.Shard s = e.s();
            boolean ok = e.each() < Double.POSITIVE_INFINITY;
            String name = (s.ability.isEmpty() ? s.name : s.ability + " (" + s.name + ")");
            out.add(new Line(new String[]{fit(name, 185), String.valueOf(s.rarity.levelFor(e.have())),
                    e.have() + "/" + s.rarity.maxShards(), String.valueOf(e.need()),
                    ok ? cost(e.each()) : "-", ok ? cost(e.total()) : "n/a", how(sv, s)},
                    new int[]{s.rarity.color, GRAY, WHITE, WHITE, GRAY, ok ? GOLD : RED, GRAY}, ROW_BG, s.id, 0));
            if (expanded.contains(s.id)) tree(out, sv, s, e.need());
            if (++shown >= 400) break;
        }
        if (entries.isEmpty()) out.add(text(search.isEmpty() ? "Everything's maxed. Nice." : "No matches.", GRAY));
    }

    private void buildFusionOnly(List<Line> out, FusionSolver sv) {
        List<ShardData.Shard> list = new ArrayList<>();
        for (ShardData.Shard s : ShardData.get().shards()) if (s.fusionOnly() && matches(s)) list.add(s);
        list.sort(Comparator.comparingDouble(sv::unitCost));

        out.add(row(new String[]{"Fusion-only shard", "Rarity", "Have", "Need", "Each", "Total", "Best fusion"}, GRAY, 0, null));
        for (ShardData.Shard s : list) {
            int have = ShardOwnership.have(s.id), need = Math.max(0, s.rarity.maxShards() - have);
            double each = sv.unitCost(s);
            boolean ok = each < Double.POSITIVE_INFINITY;
            ShardData.Recipe r = sv.bestRecipe(s);
            String fuse = r == null ? how(sv, s) : shortName(r.a()) + " + " + shortName(r.b());
            out.add(new Line(new String[]{fit(s.name + (s.ability.isEmpty() ? "" : " - " + s.ability), 140),
                    s.rarity.display(), String.valueOf(have), String.valueOf(need),
                    ok ? cost(each) : "-", ok ? cost(each * Math.max(1, need)) : "n/a", fit(fuse, 120)},
                    new int[]{s.rarity.color, GRAY, WHITE, WHITE, GRAY, ok ? GOLD : RED, GRAY}, ROW_BG, s.id, 0));
            if (expanded.contains(s.id)) tree(out, sv, s, Math.max(1, need));
        }
        if (list.isEmpty()) out.add(text("No matches.", GRAY));
    }

    private String shortName(int index) { return ShardData.get().shards().get(index).name; }

    private String how(FusionSolver sv, ShardData.Shard s) {
        return switch (sv.source(s)) {
            case BUY -> "Bazaar";
            case HUNT -> "Hunt";
            case FUSE -> "Fuse";
            case NONE -> feature.mode() == FusionSolver.Mode.COINS ? "No price" : "Can't hunt";
        };
    }

    /** The expanded fusion tree under a row, then a shopping list of what to buy/hunt. */
    private void tree(List<Line> out, FusionSolver sv, ShardData.Shard s, int amount) {
        if (amount <= 0) return;
        if (!sv.obtainable(s)) {
            out.add(indented("No route: nothing in this tree has a " + (feature.mode() == FusionSolver.Mode.COINS
                    ? "Bazaar price." : "hunting rate. Try By: Coins."), RED, 1));
            return;
        }
        FusionSolver.Node plan = sv.plan(s, amount);
        node(out, plan, 1);
        Map<ShardData.Shard, Integer> leaves = new LinkedHashMap<>();
        FusionSolver.leaves(plan, leaves);
        StringBuilder sb = new StringBuilder(feature.mode() == FusionSolver.Mode.COINS ? "Buy: " : "Hunt: ");
        boolean first = true;
        for (var e : leaves.entrySet()) {
            if (!first) sb.append(", ");
            sb.append(e.getValue()).append("x ").append(e.getKey().name);
            first = false;
        }
        out.add(indented(sb + "   = " + cost(plan.totalCost()), GOLD, 1));
    }

    private void node(List<Line> out, FusionSolver.Node n, int depth) {
        if (depth > 12) return;
        ShardData.Shard s = n.shard();
        String text;
        int color;
        if (n.recipe() == null) {
            String src = feature.mode() == FusionSolver.Mode.COINS ? "buy" : "hunt";
            text = n.amount() + "x " + s.name + "  - " + src + " (" + cost(n.totalCost() / Math.max(1, n.amount())) + " each)"
                    + (n.loop() ? "  [loop]" : "");
            color = WHITE;
        } else {
            text = n.amount() + "x " + s.name + "  - fuse " + n.fusions() + "x (makes " + n.recipe().quantity() + " each)";
            color = GREEN;
        }
        out.add(new Line(new String[]{fit(text, 330 - depth * 10), "", "", "", "", cost(n.totalCost()), ""},
                new int[]{color, GRAY, GRAY, GRAY, GRAY, GOLD, GRAY}, TREE_BG, null, depth * 10));
        for (FusionSolver.Node k : n.inputs()) node(out, k, depth + 1);
    }

    private String cost(double v) {
        if (Double.isInfinite(v) || Double.isNaN(v)) return "n/a";
        if (feature.mode() == FusionSolver.Mode.TIME) {
            if (v >= 100) return String.format(Locale.ROOT, "%.0fh", v);
            if (v >= 1) return String.format(Locale.ROOT, "%.1fh", v);
            return String.format(Locale.ROOT, "%.0fm", Math.max(1, v * 60));
        }
        double a = Math.abs(v);
        if (a >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (a >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (a >= 1e3) return String.format(Locale.ROOT, "%.1fK", v / 1e3);
        return String.valueOf(Math.round(v));
    }

    private String fit(String s, int maxW) {
        if (font.width(s) <= maxW) return s;
        while (!s.isEmpty() && font.width(s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private int button(GuiGraphicsExtractor g, int mx, int my, int rightX, int y, String label, Runnable action) {
        int w = font.width(label) + 12, x1 = rightX - w;
        boolean hover = mx >= x1 && mx < rightX && my >= y && my < y + 16;
        g.fill(x1, y, rightX, y + 16, hover ? BTN_HOVER : BTN);
        g.text(font, label, x1 + 6, y + 4, WHITE);
        buttons.add(new Button(x1, y, rightX, y + 16, action));
        return x1;
    }

    private int tabButton(GuiGraphicsExtractor g, int mx, int my, int rightX, int y, String label, boolean sel, Runnable action) {
        int x1 = button(g, mx, my, rightX, y, label, action);
        if (sel) g.fill(x1, y + 14, rightX, y + 16, ACCENT);
        return x1;
    }

    private static Line text(String s, int color) { return new Line(new String[]{s}, new int[]{color}, 0, null, 0); }
    private static Line indented(String s, int color, int depth) {
        return new Line(new String[]{s}, new int[]{color}, TREE_BG, null, depth * 10);
    }
    private static Line row(String[] cells, int color, int bg, String id) { return new Line(cells, new int[]{color}, bg, id, 0); }

    // ------------------------------------------------------------ input

    /** Typing anywhere fills the search box, so ask for typed letters the whole time this screen is open. */
    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            typing = event.x() >= boxX1 && event.x() < boxX2 && event.y() >= boxY1 && event.y() < boxY2;
            if (typing) return true;
            for (Button b : buttons) {
                if (b.contains(event.x(), event.y())) { b.action().run(); return true; }
            }
            if (event.y() >= top && event.y() < bottom) {
                for (Row r : rowHits) {
                    if (event.y() >= r.y1() && event.y() < r.y2()) {
                        if (!expanded.remove(r.shardId())) expanded.add(r.shardId());
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (event.isAllowedChatCharacter() && search.length() < 30) {
            search += event.codepointAsString();
            typing = true;
            scroll = 0;
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE && !search.isEmpty()) {
            search = search.substring(0, search.length() - 1);
            typing = true;
            scroll = 0;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll -= (int) (scrollY * 14);
        return true;
    }
}
