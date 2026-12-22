package vi.modid.client.gui;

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
import java.util.Locale;

/**
 * Hunting > Shard Planner: goal tabs along the top, and a ranked list of the shards worth getting for that goal.
 * All the rows come from {@link Planner}. The fusion trees live on {@link ShardPlannerScreen}.
 */
public class ShardBrowserScreen extends Screen {
    private static final int BG = 0xF8101018, ACCENT = 0xFF4FC3F7, WHITE = 0xFFFFFFFF,
            LIGHT = 0xFFDDDDDD, GRAY = 0xFF8E8EA4, DIVIDER = 0xFF33334A, CARD = 0xFF1E1E2A, CARD_HOVER = 0xFF262636,
            TAB_SEL = 0xFF2A2A3C, BTN = 0xFF2E2E42, BTN_HOVER = 0xFF44445E;
    private static final int KEY_ESCAPE = 256, KEY_BACKSPACE = 259;
    private static final int CHIP_H = 14, GAP = 3, PAD = 8, SEARCH_W = 110, ICON = 16;

    /** Turn on to look at the layout with made-up rows. Leave off. */
    private static final boolean SAMPLE_ROWS = false;

    // remembered between openings, and (except the search) across restarts
    private static Goal goal = Goal.DAMAGE;
    private static boolean toMax = true, hideMaxed = true;
    private static Options.Sort sort = Options.Sort.BEST_VALUE;
    private static String search = "";
    private static boolean loaded;

    private final ShardPlannerFeature feature;
    private final Screen parent;

    private Options asked;
    private long askedVersion;
    private List<Row> rows = List.of();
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

    private ShardBrowserScreen(ShardPlannerFeature feature, Screen parent) {
        super(Component.literal("Shard Planner"));
        this.feature = feature;
        this.parent = parent;
    }

    public static void open(ShardPlannerFeature feature) {
        load();
        Minecraft mc = Minecraft.getInstance();
        mc.setScreenAndShow(new ShardBrowserScreen(feature, mc.gui.screen()));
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
        refresh();

        // Smaller body text. One screen pixel less per font pixel keeps the letters crisp.
        int gui = Math.max(1, (int) minecraft.getWindow().getGuiScale());
        small = gui >= 3 ? (gui - 1f) / gui : 1f;
        lineH = (int) Math.ceil(10 * small) + 1;

        int pw = Math.min(width - 12, 520), ph = Math.min(height - 12, 350);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        Rounded.fill(g, px - 1, py - 1, pw + 2, ph + 2, 13, DIVIDER); // thin edge
        Rounded.fill(g, px, py, pw, ph, 12, BG);
        int left = px + PAD, right = px + pw - PAD;

        // title, with the way to the fusion trees and back
        g.text(font, "Shard Planner", left + 2, py + 9, ACCENT);
        int bx = right - chipWidth("Back");
        chip(g, mx, my, bx, py + 5, chipWidth("Back"), "Back", false, this::onClose);
        bx -= GAP + chipWidth("Fusion planner");
        chip(g, mx, my, bx, py + 5, chipWidth("Fusion planner"), "Fusion planner", false,
                () -> ShardPlannerScreen.open(feature));

        List<Chip> tabs = new ArrayList<>();
        for (Goal gl : Goal.values()) {
            String label = gl.icon + " " + gl.label;
            tabs.add(new Chip(label, chipWidth(label), gl == goal, () -> { goal = gl; changed(); }));
        }
        int y = flow(g, mx, my, tabs, left, right, py + 23) + 2;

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
        addControl(controls, "Sort: " + sort.label, () -> {
            sort = Options.Sort.values()[(sort.ordinal() + 1) % Options.Sort.values().length];
            changed();
        });
        addControl(controls, hideMaxed ? "Maxed: hidden" : "Maxed: shown", () -> { hideMaxed = !hideMaxed; changed(); });
        y = flow(g, mx, my, controls, left, right, y) + 3;

        // notes at the bottom
        List<String> notes = new ArrayList<>();
        if (neverRead() && !rows.isEmpty()) notes.add("Open your Attribute Menu once so your levels are right.");
        else if (!coverage.isEmpty()) notes.add(coverage);
        if (!statsNote.isEmpty()) notes.add(statsNote);
        int bottom = py + ph - 6 - notes.size() * lineH;
        for (int i = 0; i < notes.size(); i++) {
            text(g, fit(notes.get(i), right - left - 4), left + 2, bottom + 3 + i * lineH, GRAY);
        }

        list(g, mx, my, left, right, y, bottom);
    }

    private void list(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        if (bottom <= top) return;
        if (rows.isEmpty()) {
            maxScroll = 0;
            String message = neverRead() ? "Open your Attribute Menu once so the planner can read your levels."
                    : !search.isBlank() ? "Nothing matches \"" + search.trim() + "\" here."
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
            return;
        }

        int rowH = Math.max(ICON + 6, lineH * 3 + 6), step = rowH + GAP;
        int view = bottom - top, total = rows.size() * step - GAP;
        maxScroll = Math.max(0, total - view);
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        int rowRight = maxScroll > 0 ? right - 7 : right;

        g.enableScissor(left, top, right, bottom);
        for (int i = scroll / step; i < rows.size(); i++) { // only the rows in view
            int y = top - scroll + i * step;
            if (y >= bottom) break;
            boolean hover = mx >= left && mx < rowRight && my >= Math.max(y, top) && my < Math.min(y + rowH, bottom);
            row(g, rows.get(i), i + 1, left, y, rowRight - left, rowH, hover);
        }
        g.disableScissor();

        if (maxScroll > 0) {
            int thumb = Math.min(view, Math.max(14, view * view / total));
            int ty = top + (view - thumb) * scroll / maxScroll;
            Rounded.fill(g, right - 4, top, 4, view, 2, DIVIDER);
            Rounded.fill(g, right - 4, ty, 4, thumb, 2, ACCENT);
        }
    }

    /** Icon, then name / what it does / the increase, with the two prices on the right. */
    private void row(GuiGraphicsExtractor g, Row r, int rank, int x, int y, int w, int h, boolean hover) {
        Rounded.fill(g, x, y, w, h, 7, hover ? CARD_HOVER : CARD);
        g.item(icon(r.id()), x + 6, y + (h - ICON) / 2);
        int y1 = y + 4, y2 = y1 + lineH, y3 = y2 + lineH;
        int tx = x + 6 + ICON + 7, end = x + w - 7;

        // right column: both prices, the chosen one bright, then where from
        boolean maxed = r.level() >= r.maxLevel(), ready = "Ready".equals(r.source());
        boolean insta = feature.instantBuy();
        String top, middle, under = "";
        int topColor, middleColor;
        if (maxed || ready) {
            top = maxed ? "Maxed" : "Ready";
            middle = maxed ? "" : "syphon now";
            topColor = maxed ? GRAY : ACCENT;
            middleColor = GRAY;
        } else {
            top = "Insta " + price(r.instaCost());
            middle = "Order " + price(r.orderCost());
            topColor = insta ? WHITE : GRAY;
            middleColor = insta ? GRAY : WHITE;
            under = r.shards() + (r.shards() == 1 ? " shard" : " shards")
                    + (r.source().isEmpty() ? "" : ", " + r.source());
        }
        int rightW = Math.max(width("Insta 999.99M"), Math.max(width(top), Math.max(width(middle), width(under))));
        text(g, top, end - width(top), y1, topColor);
        text(g, middle, end - width(middle), y2, middleColor);
        text(g, under, end - width(under), y3, GRAY);
        int stop = end - rightW - 8; // where the left side has to end

        // line 1: rank, name, shard, New
        String number = "#" + rank;
        text(g, number, tx, y1, rank <= 3 ? ACCENT : GRAY);
        int nameX = tx + width(number) + 5;
        Rounded.fill(g, nameX, y1 + 2, 3, 3, 2, ShardRarity.parse(r.rarity()).color);
        nameX += 6;
        int tagW = r.isNew() ? width("New") + 9 : 0;
        String title = r.attributeName().isEmpty() ? r.shardName() : r.attributeName();
        String name = fit(title, stop - nameX - tagW);
        text(g, name, nameX, y1, WHITE);
        int after = nameX + width(name) + 5;
        if (r.isNew()) {
            Rounded.fill(g, after - 1, y1 - 2, width("New") + 6, lineH, 4, BTN_HOVER);
            text(g, "New", after + 2, y1, ACCENT);
            after += tagW;
        }
        if (!r.shardName().equals(title)) text(g, fit(r.shardName(), stop - after), after, y1, GRAY);

        // line 2: what it does
        String effect = r.effect().isEmpty() ? r.gainText() : r.effect();
        text(g, fit(effect, stop - tx), tx, y2, LIGHT);

        // line 3: the increase, level bar, then how this row compares with the best one and the one below
        int cx = tx;
        if (!r.gainText().isEmpty() && !r.gainText().equals(effect)) {
            String gain = fit(r.gainText() + (r.estimated() ? " (est.)" : ""), (stop - tx) / 2);
            text(g, gain, cx, y3, ACCENT);
            cx += width(gain) + 8;
        } else if (r.estimated()) {
            text(g, "est.", cx, y3, GRAY);
            cx += width("est.") + 8;
        }
        String level = "Lv " + r.level() + "/" + r.maxLevel();
        if (cx + width(level) <= stop) text(g, level, cx, y3, GRAY);
        cx += width(level) + 5;
        int barY = y3 + Math.max(1, (lineH - 6) / 2);
        int levelW = Math.min(40, Math.max(16, w / 12));
        if (cx + levelW <= stop) {
            bar(g, cx, barY, levelW, r.maxLevel() > 0 ? (double) r.level() / r.maxLevel() : 0, GRAY);
        }
        cx += levelW + 10;

        String lead = Double.isNaN(r.lead()) ? "" : String.format(Locale.ROOT, "%.1fx the next", r.lead());
        int leadX = stop - width(lead);
        int strengthW = Math.min(90, leadX - 6 - cx);
        if (strengthW >= 20) {
            bar(g, cx, barY, strengthW, r.strength(), ACCENT);
            cx += strengthW + 6;
        }
        if (cx + width(lead) <= stop) text(g, lead, cx, y3, LIGHT);
    }

    private static ItemStack icon(String shardId) {
        ShardData.Shard shard = ShardData.get().byId(shardId);
        ItemStack stack = shard == null ? ItemStack.EMPTY : BazaarItems.icon(shard.bazaarId);
        return stack.isEmpty() ? new ItemStack(Items.PRISMARINE_SHARD) : stack;
    }

    private static String price(double coins) {
        return Double.isNaN(coins) || Double.isInfinite(coins) ? "no price" : Text.coins(coins);
    }

    private void bar(GuiGraphicsExtractor g, int x, int y, int w, double part, int color) {
        Rounded.fill(g, x, y, w, 4, 2, DIVIDER);
        if (part > 0) Rounded.fill(g, x, y, Math.max(4, (int) Math.round(w * Math.min(1, part))), 4, 2, color);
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
    }

    // ------------------------------------------------------------ text

    private void text(GuiGraphicsExtractor g, String s, int x, int y, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(small, small);
        g.text(font, s, 0, 0, color);
        g.pose().popMatrix();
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
        Options now = new Options(goal, toMax, feature.instantBuy(), sort, search.trim(), hideMaxed);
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
                    "+5 Strength", i % 3 == 0, i, cost, cost * 0.8,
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
        o.addProperty("to_max", toMax);
        o.addProperty("hide_maxed", hideMaxed);
        try (Writer w = Files.newBufferedWriter(file())) {
            new Gson().toJson(o, w);
        } catch (IOException e) {
            // not worth bothering the player about
        }
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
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
        if (event.key() == KEY_ESCAPE && !search.isEmpty()) {
            search = "";
            typing = false;
            scroll = 0;
            return true;
        }
        if (event.key() == KEY_BACKSPACE && !search.isEmpty()) {
            search = search.substring(0, search.length() - 1);
            typing = true;
            scroll = 0;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) (scrollY * 20)));
        return true;
    }
}
