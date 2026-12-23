package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.bazaar.BazaarItems;
import vi.modid.client.HuntingClient;
import vi.modid.core.ConfigManager;
import vi.modid.hunting.ShardData;
import vi.modid.hunting.ShardPlannerFeature;
import vi.modid.hunting.ShardRarity;
import vi.modid.hunting.planner.Goal;
import vi.modid.hunting.planner.Options;
import vi.modid.hunting.planner.Planner;
import vi.modid.hunting.planner.Row;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Hunting > Shard Planner: goal tabs along the top, and a ranked list of the shards worth getting for that goal.
 * All the rows come from {@link Planner}. The same screen, opened as the Fusion Planner, lists fusions instead.
 */
public class ShardBrowserScreen extends Screen {
    private static final int BG = 0xF8101018, ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
            LIGHT = 0xFFDDDDDD, GRAY = 0xFF8E8EA4, DIVIDER = 0xFF33334A, CARD = 0xFF1E1E2A, CARD_HOVER = 0xFF262636,
            TAB_SEL = 0xFF2A2A3C, BTN = 0xFF2E2E42, BTN_HOVER = 0xFF44445E;
    private static final int CHIP_H = 14, GAP = 3, PAD = 8, SEARCH_W = 110, ICON = 16,
            ROW_H = 23, ROW_GAP = 1;

    /** Turn on to look at the layout with made-up rows. Leave off. */
    private static final boolean SAMPLE_ROWS = false;

    // remembered between openings, and (except the search) across restarts
    private static Goal goal = Goal.DAMAGE;
    private static boolean toMax = true, hideMaxed = true;
    private static Options.Sort sort = Options.Sort.BEST_VALUE;
    private static String search = "";
    private static String subFilter; // null = all of the goal
    private static boolean loaded;
    private static final int LINE_ROW = 13;

    private final boolean fusion; // the Fusion Planner: same screen, fusion lists and fusion steps
    private String openId; // the row whose fusion steps are showing

    /** One line of the fusion steps under a row. {@code buy} is the shard to search when clicked, or null. */
    private record Step(String text, int indent, String cost, int color, String buy) {}

    private final ShardPlannerFeature feature;
    private final Screen parent;

    private Options asked;
    private long askedVersion;
    private List<Row> rows = List.of();
    private List<String> subs = List.of();
    private Row hovered;
    private boolean sortOpen;
    private Hit sortButton;
    private final List<Hit> menuHits = new ArrayList<>();
    private String coverage = "", statsNote = "";

    private final List<Hit> hits = new ArrayList<>();
    private int scroll, maxScroll;
    private boolean typing;
    private float small = 1f;
    private int lineH = 11;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    /** A tab or button waiting to be placed. A null label is the search box. */
    private record Chip(String label, int width, boolean selected, Runnable action) {}

    private ShardBrowserScreen(ShardPlannerFeature feature, Screen parent, boolean fusion) {
        super(Component.literal(fusion ? "Fusion Planner" : "Shard Planner"));
        this.fusion = fusion;
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(ShardPlannerFeature feature) {
        load();
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ShardBrowserScreen(feature, mc.gui.screen(), false));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void tick() {
        // nothing else refreshes prices or the item list (for icons) while this screen is open
        HuntingClient.BAZAAR.tick();
        ItemPricer.tickShared();
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        hits.clear();
        menuHits.clear();
        hovered = null;
        refresh();

        // Smaller body text. One screen pixel less per font pixel keeps the letters crisp.
        int gui = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        small = gui >= 3 ? (gui - 1f) / gui : 1f;
        lineH = (int) Math.ceil(10 * small) + 1;

        int pw = Math.min(width - 12, 720), ph = Math.min(height - 12, 440);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        Rounded.fill(g, px - 1, py - 1, pw + 2, ph + 2, 13, DIVIDER); // thin edge
        Rounded.fill(g, px, py, pw, ph, 12, BG);
        int left = px + PAD, right = px + pw - PAD;

        // title, with the way to the fusion trees and back
        g.text(font, fusion ? "Fusion Planner" : "Shard Planner", left + 2, py + 9, ACCENT);
        int bx = right - chipWidth("Back");
        chip(g, mx, my, bx, py + 5, chipWidth("Back"), "Back", false, this::onClose);
        if (!fusion) {
            bx -= GAP + chipWidth("Fusion planner");
            chip(g, mx, my, bx, py + 5, chipWidth("Fusion planner"), "Fusion planner", false,
                    () -> Minecraft.getInstance().setScreenAndShow(new ShardBrowserScreen(feature, this, true)));
        }

        int y = py + 23;
        if (!fusion) { // the Fusion Planner is one plain list, with no tabs or filters
            List<Chip> tabs = new ArrayList<>();
            for (Goal gl : Goal.values()) {
                String label = gl.icon + " " + gl.label;
                tabs.add(new Chip(label, chipWidth(label), gl == goal, () -> { goal = gl; subFilter = null; changed(); }));
            }
            y = flow(g, mx, my, tabs, left, right, py + 23) + 2;

            if (!subs.isEmpty()) {
                List<Chip> narrow = new ArrayList<>();
                narrow.add(new Chip("All", chipWidth("All"), asked.sub() == null, () -> { subFilter = null; changed(); }));
                for (String s : subs) {
                    narrow.add(new Chip(s, chipWidth(s), s.equals(asked.sub()), () -> { subFilter = s; changed(); }));
                }
                y = flow(g, mx, my, narrow, left, right, y) + 2;
            }
        }

        g.fill(left, y, right, y + 1, DIVIDER);
        y += 4;

        List<Chip> controls = new ArrayList<>();
        controls.add(new Chip(null, SEARCH_W, false, () -> typing = true));
        addControl(controls, toMax ? "Cost to max" : "Next level", () -> { toMax = !toMax; changed(); });
        addControl(controls, feature.instantBuy() ? "Insta-buy" : "Buy order", () -> {
            feature.buyPrice.cycle();
            ConfigManager.save();
            scroll = 0;
        });
        if (!fusion) {
            String sortLabel = "Sort: " + sort.label + (sortOpen ? " \u25b2" : " \u25bc");
            addControl(controls, sortLabel, () -> sortOpen = true);
            addControl(controls, hideMaxed ? "Maxed: hidden" : "Maxed: shown", () -> { hideMaxed = !hideMaxed; changed(); });
        }
        y = flow(g, mx, my, controls, left, right, y) + 3;

        // the bottom: the row under the mouse (or coverage), then the stats note
        int noteLines = statsNote.isEmpty() ? 1 : 2;
        int bottom = py + ph - 5 - noteLines * lineH;
        list(g, mx, my, left, right, y, bottom);

        String note = hovered != null ? describe(hovered)
                : coverage;
        text(g, fit(note, right - left - 4), left + 2, bottom + 3, hovered != null ? LIGHT : GRAY);
        if (!statsNote.isEmpty()) text(g, fit(statsNote, right - left - 4), left + 2, bottom + 3 + lineH, GRAY);

        if (sortOpen && sortButton != null) sortMenu(g, mx, my);
    }

    /** What a shard does, plus where its shards come from, for the row under the mouse. */
    private static String describe(Row r) {
        String s = r.shardName() + ": " + (r.effect().isEmpty() ? r.gainText() : r.effect());
        if (r.shards() > 0 && !r.source().isEmpty()) s = r.source() + ", " + r.shards() + " to buy. " + s;
        if (r.estimated()) s += " (estimate)";
        return s;
    }

    private void sortMenu(GuiGraphicsExtractor g, int mx, int my) {
        Options.Sort[] all = Options.Sort.values();
        int w = sortButton.w();
        for (Options.Sort s : all) w = Math.max(w, chipWidth(s.label));
        int itemH = lineH + 3, h = all.length * itemH + 6;
        int x = Math.max(2, Math.min(sortButton.x(), width - w - 2));
        int y = Math.max(2, Math.min(sortButton.y() + CHIP_H + 2, height - h - 2));
        g.nextStratum(); // above the rows and their icons
        Rounded.fill(g, x - 1, y - 1, w + 2, h + 2, 7, DIVIDER);
        Rounded.fill(g, x, y, w, h, 6, BG | 0xFF000000);
        int iy = y + 3;
        for (Options.Sort s : all) {
            Hit hit = new Hit(x + 2, iy, w - 4, itemH, () -> { sort = s; sortOpen = false; changed(); });
            if (hit.contains(mx, my)) Rounded.fill(g, hit.x(), hit.y(), hit.w(), hit.h(), 4, BTN_HOVER);
            text(g, s.label, x + 6, iy + 2, s == sort ? ACCENT : WHITE);
            menuHits.add(hit);
            iy += itemH;
        }
    }

    /** Left edges of the name, gain and number columns, worked out once per frame from the list's width. */
    private record Columns(int rank, int icon, int name, int nameW, int gain, int gainW,
                           int shards, int shardsW, int insta, int order, int priceW) {}

    private List<Row> measured; // the rows the longest name below was worked out for
    private float measuredSmall;
    private int longestName;

    /** Width of the widest "dot, name, level, New" in the list. */
    private int longestName() {
        if (measured == rows && measuredSmall == small) return longestName;
        measured = rows;
        measuredSmall = small;
        longestName = width("Shard");
        for (Row r : rows) {
            int w = 6 + width(title(r)) + 5 + width("Lv " + r.level() + "/" + r.maxLevel())
                    + (r.isNew() ? width("New") + 5 : 0);
            longestName = Math.max(longestName, w);
        }
        return longestName;
    }

    private static String title(Row r) {
        return r.attributeName().isEmpty() ? r.shardName() : r.attributeName();
    }

    /** Draws the whole text, squeezing it smaller when the room is short, so nothing is ever cut off. */
    private void whole(GuiGraphicsExtractor g, String s, int x, int y, int maxW, int color) {
        int w = width(s);
        float scale = w <= maxW || w == 0 ? small : small * Math.max(1, maxW) / w;
        if (scale < small * 0.8f) { // any smaller cannot be read: cut it instead, the full text is in the bottom line
            scale = small * 0.8f;
            while (!s.isEmpty() && font.width(s + "...") * scale > maxW) s = s.substring(0, s.length() - 1);
            s += "...";
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y + (small - scale) * 4);
        g.pose().scale(scale, scale);
        g.text(font, s, 0, 0, color);
        g.pose().popMatrix();
    }

    private Columns columns(int x, int w) {
        int gap = 6;
        int rankW = Math.max(width("999"), width("#"));
        int shardsW = Math.max(width("96 / 96"), width("Shards"));
        int priceW = Math.max(width("999.99M"), Math.max(width("Insta to max"), width("Order next lvl")));
        int rank = x + 4, icon = rank + rankW + 3, name = icon + ICON + 4;
        int order = x + w - 5 - priceW, insta = order - gap - priceW;
        // on a small window only the price you are buying at is shown, so the names have room
        if (w < 430) order = insta = x + w - 5 - priceW;
        int shards = insta - gap - shardsW;
        int flex = Math.max(0, shards - gap - name);
        // the gain starts just past the longest name in the list, and always keeps a fair share of the room
        int nameW = Math.min(longestName() + 12, flex * 55 / 100);
        return new Columns(rank, icon, name, nameW, name + nameW + gap, Math.max(0, flex - nameW - gap),
                shards, shardsW, insta, order, priceW);
    }

    private void list(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        if (bottom <= top) return;
        if (rows.isEmpty() || neverRead()) {
            maxScroll = 0;
            String message = neverRead() ? "No data found. Open your Attribute Menu and scroll through every page."
                    : !search.isBlank() ? "Nothing matches \"" + search.trim() + "\" here."
                    : fusion ? "Nothing is cheaper to fuse than buy right now."
                    : "Nothing for " + goal.label + " right now.";
            int ty = top + Math.max(0, (bottom - top) / 2 - lineH);
            for (var line : font.split(Component.literal(message), (int) ((right - left - 16) / small))) {
                g.pose().pushMatrix();
                g.pose().translate((left + right - font.width(line) * small) / 2f, ty);
                g.pose().scale(small, small);
                g.text(font, line, 0, 0, LIGHT);
                g.pose().popMatrix();
                ty += lineH;
            }
            if (neverRead()) { // how to get there, quieter and centred under the message
                String command = "/attributemenu";
                text(g, command, (left + right - width(command)) / 2, ty + 4, GRAY);
            }
            return;
        }

        // column headings; the scrollbar's room is always kept so they do not move
        int rowRight = right - 7;
        Columns c = columns(left, rowRight - left);
        boolean insta = feature.instantBuy();
        String target = toMax ? " to max" : " next lvl";
        text(g, "#", c.rank(), top, GRAY);
        text(g, "Shard", c.name(), top, GRAY);
        text(g, "You gain", c.gain(), top, GRAY);
        textRight(g, "Shards", c.shards() + c.shardsW(), top, GRAY);
        boolean both = c.order() != c.insta();
        if (both || insta) textRight(g, "Insta" + target, c.insta() + c.priceW(), top, insta ? ACCENT : GRAY);
        if (both || !insta) textRight(g, "Order" + target, c.order() + c.priceW(), top, insta ? GRAY : ACCENT);
        top += lineH + 1;

        int step = ROW_H + ROW_GAP;
        int open = -1;
        for (int i = 0; fusion && openId != null && i < rows.size(); i++) if (rows.get(i).id().equals(openId)) open = i;
        List<Step> steps = open < 0 ? List.of() : steps(rows.get(open));
        int extra = steps.size() * LINE_ROW;
        int view = bottom - top, total = rows.size() * step - ROW_GAP + extra;
        if (view <= 0) return;
        maxScroll = Math.max(0, total - view);
        scroll = Math.max(0, Math.min(maxScroll, scroll));

        g.enableScissor(left, top, right, bottom);
        for (int i = 0; i < rows.size(); i++) { // only the rows in view are drawn
            int y = top - scroll + i * step + (open >= 0 && i > open ? extra : 0);
            if (y >= bottom) break;
            if (i == open) steps(g, mx, my, steps, left + 24, y + step, rowRight, top, bottom);
            if (y + ROW_H <= top) continue;
            boolean hover = !sortOpen && mx >= left && mx < rowRight
                    && my >= Math.max(y, top) && my < Math.min(y + ROW_H, bottom);
            if (hover) hovered = rows.get(i);
            row(g, c, rows.get(i), i + 1, left, y, rowRight - left, hover);
            // Shard Planner: a click searches the Bazaar. Fusion Planner: a click shows how to fuse it.
            int clickTop = Math.max(y, top), clickHeight = Math.min(y + ROW_H, bottom) - clickTop;
            String shard = rows.get(i).shardName(), id = rows.get(i).id();
            if (clickHeight > 0) hits.add(new Hit(left, clickTop, rowRight - left, clickHeight,
                    fusion ? () -> openId = id.equals(openId) ? null : id : () -> searchBazaar(shard)));
        }
        g.disableScissor();

        if (maxScroll > 0) {
            int thumb = Math.min(view, Math.max(14, view * view / total));
            int ty = top + (view - thumb) * scroll / maxScroll;
            Rounded.fill(g, right - 4, top, 4, view, 2, DIVIDER);
            Rounded.fill(g, right - 4, ty, 4, thumb, 2, ACCENT);
        }
    }

    private List<Step> steps(Row r) {
        List<Step> out = new ArrayList<>();
        if (r.level() >= r.maxLevel()) out.add(new Step("Already maxed.", 0, "", GRAY, null));
        else if (r.shards() == 0) out.add(new Step("You already have enough in your Hunting Box.", 0, "", ACCENT, null));
        else {
            var plan = Planner.plan(r.id(), r.shards(), feature.instantBuy());
            if (plan == null) out.add(new Step("No route: something in it has no Bazaar price.", 0, "", GRAY, null));
            else {
                double listed = feature.instantBuy() ? r.instaCost() : r.orderCost(); // the cheaper of the two ways
                if (plan.recipe() != null && listed < plan.totalCost() * 0.999) {
                    out.add(new Step("Buying it is cheaper than fusing (click to search it)", 0, price(listed), ACCENT,
                            r.shardName()));
                }
                node(out, plan, 0);
                var leaves = new java.util.LinkedHashMap<ShardData.Shard, Integer>();
                vi.modid.hunting.FusionSolver.leaves(plan, leaves);
                out.add(new Step("Shopping list (click one to search it)", 0, Text.coins(plan.totalCost()), ACCENT, null));
                leaves.forEach((shard, amount) ->
                        out.add(new Step(amount + "x " + shard.name, 1, "", WHITE, shard.name)));
            }
        }
        return out;
    }

    /** "21x Tempest = fuse 10x A + 10x B", then the same for any of those that are themselves fused. */
    private void node(List<Step> out, vi.modid.hunting.FusionSolver.Node n, int depth) {
        if (depth > 12 || n.recipe() == null) return; // bought shards are in the shopping list
        StringBuilder two = new StringBuilder();
        for (var k : n.inputs()) {
            two.append(two.length() == 0 ? "" : " + ").append(k.amount()).append("x ").append(k.shard().name);
        }
        out.add(new Step(n.amount() + "x " + n.shard().name + " = fuse " + two, depth, price(n.totalCost()), WHITE, null));
        for (var k : n.inputs()) node(out, k, depth + 1);
    }

    private void steps(GuiGraphicsExtractor g, int mx, int my, List<Step> steps, int x, int y, int right, int top,
                       int bottom) {
        for (Step s : steps) {
            int h = LINE_ROW - 1, clickTop = Math.max(y, top), clickHeight = Math.min(y + h, bottom) - clickTop;
            if (clickHeight > 0) {
                boolean over = s.buy() != null && mx >= x && mx < right && my >= clickTop && my < clickTop + clickHeight;
                Rounded.fill(g, x, y, right - x, h, 3, over ? CARD_HOVER : TAB_SEL);
                int ty = y + (h - (int) (8 * small)) / 2;
                whole(g, s.text(), x + 6 + s.indent() * 12, ty, right - x - s.indent() * 12 - 90, s.color());
                textRight(g, s.cost(), right - 6, ty, GRAY);
                if (s.buy() != null) {
                    String shard = s.buy();
                    hits.add(new Hit(x, clickTop, right - x, clickHeight, () -> searchBazaar(shard)));
                }
            }
            y += LINE_ROW;
        }
    }

    /** One line: rank, icon, name and level, the gain, shards had / needed, then both totals. */
    private void row(GuiGraphicsExtractor g, Columns c, Row r, int rank, int x, int y, int w, boolean hover) {
        Rounded.fill(g, x, y, w, ROW_H, 4, hover ? CARD_HOVER : CARD);
        g.item(icon(r.id()), c.icon(), y + (ROW_H - ICON) / 2);
        int ty = y + (ROW_H - (int) (8 * small)) / 2;
        text(g, String.valueOf(rank), c.rank(), ty, rank <= 3 ? ACCENT : GRAY);

        // name, level, New
        Rounded.fill(g, c.name(), ty + 2, 3, 3, 2, ShardRarity.parse(r.rarity()).color);
        String level = "Lv " + r.level() + "/" + r.maxLevel();
        int tagW = r.isNew() ? width("New") + 5 : 0;
        String name = title(r);
        int room = Math.max(1, c.nameW() - 6 - width(level) - 5 - tagW);
        int nx = c.name() + 6;
        whole(g, name, nx, ty, room, WHITE);
        nx += Math.min(width(name), room) + 5;
        text(g, level, nx, ty, GRAY);
        if (r.isNew()) text(g, "New", nx + width(level) + 5, ty, ACCENT);

        // what you gain
        String gain = r.gainText().isEmpty() ? r.effect() : r.gainText();
        whole(g, gain, c.gain(), ty, c.gainW(), LIGHT);

        boolean maxed = r.level() >= r.maxLevel(), ready = "Ready".equals(r.source());
        textRight(g, r.have() + " / " + r.need(), c.shards() + c.shardsW(), ty, ready && !maxed ? ACCENT : LIGHT);

        boolean insta = feature.instantBuy();
        String instaText = maxed ? "Maxed" : ready ? "Ready" : price(r.instaCost());
        String orderText = maxed ? "Maxed" : ready ? "Ready" : price(r.orderCost());
        int bright = ready && !maxed ? ACCENT : maxed ? GRAY : WHITE;
        boolean both = c.order() != c.insta();
        if (both || insta) textRight(g, instaText, c.insta() + c.priceW(), ty, insta ? bright : GRAY);
        if (both || !insta) textRight(g, orderText, c.order() + c.priceW(), ty, insta ? GRAY : bright);
    }

    /** One command for one click. Hypixel opens the Bazaar over this screen. */
    private static void searchBazaar(String shardName) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.connection.sendCommand("bz " + shardName + " Shard");
    }

    private static ItemStack icon(String shardId) {
        ShardData.Shard shard = ShardData.get().byId(shardId);
        ItemStack stack = shard == null ? ItemStack.EMPTY : BazaarItems.icon(shard.bazaarId);
        return stack.isEmpty() ? new ItemStack(Items.PRISMARINE_SHARD) : stack;
    }

    private static String price(double coins) {
        return Double.isNaN(coins) || Double.isInfinite(coins) ? "no price" : Text.coins(coins);
    }

    // ------------------------------------------------------------ tabs and buttons

    private void addControl(List<Chip> list, String label, Runnable action) {
        list.add(new Chip(label, chipWidth(label), false, action));
    }

    private int chipWidth(String label) { return width(label) + 10; }

    /** Places chips left to right, wrapping when a line is full. Returns the y below the last line. */
    private int flow(GuiGraphicsExtractor g, int mx, int my, List<Chip> chips, int left, int right, int y) {
        int x = left;
        for (Chip c : chips) {
            if (x > left && x + c.width() > right) {
                x = left;
                y += CHIP_H + GAP;
            }
            if (c.label() == null) {
                TextBox.draw(g, font, x, y, x + c.width(), y + CHIP_H, search, "Search...", typing, mx, my);
                hits.add(new Hit(x, y, c.width(), CHIP_H, c.action()));
            } else {
                chip(g, mx, my, x, y, c.width(), c.label(), c.selected(), c.action());
            }
            x += c.width() + GAP;
        }
        return y + CHIP_H;
    }

    private void chip(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, String label, boolean selected,
                      Runnable action) {
        Hit hit = new Hit(x, y, w, CHIP_H, action);
        Rounded.fill(g, x, y, w, CHIP_H, 6, hit.contains(mx, my) ? BTN_HOVER : selected ? TAB_SEL : BTN);
        if (selected) Rounded.fill(g, x + 5, y + CHIP_H - 2, w - 10, 2, 1, ACCENT);
        text(g, label, x + 5, y + (CHIP_H - (int) (8 * small)) / 2, selected ? ACCENT : WHITE);
        hits.add(hit);
        if (label.startsWith("Sort: ")) sortButton = hit;
    }

    // ------------------------------------------------------------ text

    private void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(small, small);
        g.text(font, s, 0, 0, color);
        g.pose().popMatrix();
    }

    private void textRight(GuiGraphicsExtractor g, String s, int right, int y, int color) {
        text(g, s, right - width(s), y, color);
    }

    private int width(String s) { return (int) Math.ceil(font.width(s) * small); }

    private String fit(String s, int maxW) {
        if (maxW <= 0) return "";
        if (width(s) <= maxW) return s;
        while (!s.isEmpty() && width(s + "...") > maxW) s = s.substring(0, s.length() - 1);
        return s.isEmpty() ? "" : s + "...";
    }

    // ------------------------------------------------------------ data

    /** Asks the planner again only when a choice or its data has changed. */
    private void refresh() {
        if (fusion) { // every shard that is cheaper to fuse than to buy, cheapest first
            Options cheap = new Options(null, toMax, feature.instantBuy(), Options.Sort.CHEAPEST, search.trim(), true,
                    null, Options.Show.CHEAPER_TO_FUSE);
            load(cheap);
            return;
        }
        subs = Planner.subFilters(goal);
        String narrow = subFilter != null && subs.contains(subFilter) ? subFilter : null;
        Options now = new Options(goal, toMax, feature.instantBuy(), sort, search.trim(), hideMaxed, narrow,
                Options.Show.ALL);
        load(now);
    }

    private void load(Options now) {
        long version = Planner.version();
        if (now.equals(asked) && version == askedVersion) return;
        asked = now;
        askedVersion = version;
        rows = SAMPLE_ROWS ? sampleRows() : Planner.rows(now);
        coverage = Planner.coverage();
        statsNote = Planner.statsNote();
    }

    /** The coverage note counts attributes read, so "0 of ..." means the Attribute Menu has never been seen. */
    private boolean neverRead() { return coverage.startsWith("0 "); }

    private void changed() {
        scroll = 0;
        save();
    }

    private static List<Row> sampleRows() {
        List<Row> out = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            double cost = i % 7 == 0 ? Double.NaN : 1_234_567d * (i + 1);
            out.add(new Row("C" + (i + 1), "Sample Shard " + i, "A Rather Long Attribute Name " + i,
                    ShardRarity.values()[i % 5].name(), "Grants extra Strength while doing things", i % 11, 10,
                    "+5 Strength", i % 3 == 0, i, i % 20, 32, cost, cost * 0.8,
                    i % 4 == 0 ? "Ready" : "Bazaar", 1.0 / (i + 1), i == 39 ? Double.NaN : 2.3, i % 6 == 0));
        }
        return out;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("skyhub_shard_browser.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.exists(file())) return;
        try (Reader r = Files.newBufferedReader(file())) {
            JsonObject o = new Gson().fromJson(r, JsonObject.class);
            if (o.has("goal")) goal = Goal.valueOf(o.get("goal").getAsString());
            if (o.has("sub")) subFilter = o.get("sub").getAsString();
            if (o.has("sort")) sort = Options.Sort.valueOf(o.get("sort").getAsString());
            if (o.has("to_max")) toMax = o.get("to_max").getAsBoolean();
            if (o.has("hide_maxed")) hideMaxed = o.get("hide_maxed").getAsBoolean();
        } catch (IOException | RuntimeException e) {
            // a broken file only loses the remembered choices
        }
    }

    private static void save() {
        JsonObject o = new JsonObject();
        o.addProperty("goal", goal.name());
        o.addProperty("sort", sort.name());
        if (subFilter != null) o.addProperty("sub", subFilter);
        o.addProperty("to_max", toMax);
        o.addProperty("hide_maxed", hideMaxed);
        try (Writer w = Files.newBufferedWriter(file())) {
            new Gson().toJson(o, w);
        } catch (IOException e) {
            // not worth bothering the player about
        }
    }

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
        if (sortOpen) { // the menu takes the next click, wherever it is
            sortOpen = false;
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                for (Hit h : menuHits) {
                    if (h.contains(event.x(), event.y())) { h.action().run(); break; }
                }
            }
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            typing = false;
            for (Hit h : hits) {
                if (h.contains(event.x(), event.y())) { h.action().run(); return true; }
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
        if (event.key() == InputConstants.KEY_ESCAPE && sortOpen) {
            sortOpen = false;
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE && !search.isEmpty()) {
            search = "";
            typing = false;
            scroll = 0;
            return true;
        }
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
        sortOpen = false;
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 20)));
        return true;
    }
}
