package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import vi.modid.client.GreenhouseClient;
import vi.modid.client.ItemSearchClient;
import vi.modid.client.ShoppingListPanel;
import vi.modid.core.Clipboard;
import vi.modid.diana.SkyBlockItems;
import vi.modid.greenhouse.GreenhouseData;
import vi.modid.greenhouse.GreenhouseFeature;
import vi.modid.greenhouse.GreenhousePrices;
import vi.modid.greenhouse.Layout;
import vi.modid.greenhouse.LayoutRules;
import vi.modid.greenhouse.MutationRanker;
import vi.modid.greenhouse.MutationRanker.Rank;
import vi.modid.greenhouse.Plant;
import vi.modid.greenhouse.Plants;
import vi.modid.greenhouse.Suggestions;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Greenhouse Planner: draw a layout on the 10 x 10 slots, see which mutations are worth growing, and list what a layout
 * still needs. Opened from Farming > Greenhouse or /lodestone greenhouse.
 */
public class GreenhouseScreen extends Screen {
    private static final int GOLD = 0xFFFFD54F, BROWN = 0xFFC98A4B, SIZE = Layout.SIZE;
    private static final int ICON = 18, COLS = 6, ROW = 22;

    private enum Tab {
        PLAN("Planner"), GROW("What To Grow"), SHOP("Shopping List");

        final String label;
        Tab(String label) { this.label = label; }
    }

    private enum Sort {
        PROFIT("Most Profit"), NOW("Can Grow Now"), NEW("Not Analyzed"), EASY("Easiest First");

        final String label;
        Sort(String label) { this.label = label; }
    }

    // kept while the game runs, so it opens where you left it
    private static Tab tab = Tab.PLAN;
    private static Sort sort = Sort.PROFIT;
    private static String selected = "wheat";
    private static boolean placeSpot; // place a free spot for the mutation instead of the plant itself

    private final Screen parent;
    private final Ui ui = new Ui();
    private final GreenhouseData data = GreenhouseClient.DATA;
    private final GreenhouseFeature feature = GreenhouseClient.feature();
    private final Deque<Layout> undo = new ArrayDeque<>();
    private int scroll, sideScroll;
    private boolean slots; // clicking locks and unlocks slots
    private String renaming; // what is typed so far, null when not renaming
    private String message = "";
    private long messageUntil, deleteUntil;

    private int gridX, gridY, cell;
    private int dragButton = -1, dragCell = -1;
    private boolean dragPuts, dragOpens;

    private Layout ruled;
    private int ruledStamp, stamp; // stamp changes whenever the layout does
    private LayoutRules rules;
    private final boolean[] couldGrow = new boolean[SIZE * SIZE]; // empty slots with a green dot

    private List<Rank> ranks = List.of();
    private Map<String, Long> owned = Map.of();
    private long rankedAt;
    private int rankedDone = -1;

    public GreenhouseScreen(Screen parent) {
        super(Component.literal("Greenhouse Planner"));
        this.parent = parent;
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() {
        data.flush();
        Minecraft.getInstance().setScreenAndShow(parent);
    }

    @Override
    public void added() {
        super.added();
        minecraft.textInputManager().startTextInput(this);
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        data.flush();
        super.removed();
    }

    private Layout layout() { return data.current(); }

    private boolean[] open() { return data.openFor(layout()); }

    private LayoutRules rules() {
        if (rules == null || ruled != layout() || ruledStamp != stamp) {
            ruled = layout();
            ruledStamp = stamp;
            rules = new LayoutRules(ruled);
            for (int i = 0; i < couldGrow.length; i++) couldGrow[i] = !rules.sprouts(i % SIZE, i / SIZE, null).isEmpty();
        }
        return rules;
    }

    private void say(String text) {
        message = text;
        messageUntil = System.currentTimeMillis() + 5_000;
    }

    // ------------------------------------------------------------ rendering

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        ui.begin();
        ItemPricer.tickShared();
        Suggestions.want(open());

        int pw = Math.min(width - 12, 520), ph = Math.min(height - 12, 330);
        int px = (width - pw) / 2, py = (height - ph) / 2;
        ui.panel(g, px, py, pw, ph);
        int left = px + Ui.PAD, right = px + pw - Ui.PAD, top = py + 23, bottom = py + ph - 6;
        ui.title(g, "Greenhouse", left + 2, py + 9);
        ui.chipRight(g, mx, my, right, py + 5, "Back", this::onClose);
        int x = left + 72;
        for (Tab t : Tab.values()) {
            int w = ui.chipWidth(t.label);
            ui.chip(g, mx, my, x, py + 5, w, t.label, tab == t, () -> { tab = t; scroll = 0; slots = false; });
            x += w + Ui.GAP;
        }
        g.fill(left, top, right, top + 1, Ui.DIVIDER);
        top += 5;
        switch (tab) {
            case PLAN -> plan(g, mx, my, left, right, top, bottom);
            case GROW -> grow(g, mx, my, left, right, top, bottom);
            case SHOP -> shop(g, mx, my, left, right, top, bottom);
        }
    }

    private void picture(GuiGraphicsExtractor g, String id, int x, int y, int size) {
        g.blit(RenderPipelines.GUI_TEXTURED, GreenhouseClient.picture(id), x, y, 0f, 0f, size, size, 64, 64, 64, 64);
    }

    private void picture(GuiGraphicsExtractor g, String id, int x, int y, int size, int argb) {
        g.blit(RenderPipelines.GUI_TEXTURED, GreenhouseClient.picture(id), x, y, 0f, 0f, size, size, 64, 64, 64, 64, argb);
    }

    // ------------------------------------------------------------ planner

    private void plan(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        int foot = Ui.CHIP_H + 5;
        cell = Math.max(12, Math.min(26, Math.min((bottom - top - foot) / SIZE, (right - left - COLS * ICON - 130) / SIZE)));
        int gridSize = cell * SIZE, paletteW = COLS * ICON + 6;
        gridX = left + paletteW + 6;
        gridY = top;
        palette(g, mx, my, left, top, bottom - foot);
        grid(g, mx, my);
        int sideX = gridX + gridSize + 8;
        int over = cellAt(mx, my);
        if (slots) slotHelp(g, mx, my, sideX, right, top);
        else if (over >= 0) slotInfo(g, over % SIZE, over / SIZE, sideX, right, top, bottom - foot);
        else plantInfo(g, mx, my, sideX, right, top, bottom - foot);
        footer(g, mx, my, left, right, bottom - Ui.CHIP_H);
    }

    private void palette(GuiGraphicsExtractor g, int mx, int my, int x0, int top, int bottom) {
        List<Plant> all = new ArrayList<>(Plants.all());
        int rows = (all.size() + COLS - 1) / COLS, view = bottom - top;
        scroll = Math.max(0, Math.min(rows * ICON - view, scroll));
        g.enableScissor(x0, top, x0 + COLS * ICON, bottom);
        ui.clip(top, bottom);
        for (int i = 0; i < all.size(); i++) {
            Plant p = all.get(i);
            int x = x0 + i % COLS * ICON, y = top + i / COLS * ICON - scroll;
            if (y + ICON <= top || y >= bottom) continue;
            boolean hover = mx >= x && mx < x + ICON && my >= Math.max(y, top) && my < Math.min(y + ICON, bottom);
            boolean on = p.id().equals(selected);
            Rounded.fill(g, x, y, ICON - 1, ICON - 1, 4, on ? Ui.ACCENT : hover ? Ui.BTN_HOVER : p.mutation() ? Ui.TAB_SEL : Ui.CARD);
            if (on) Rounded.fill(g, x + 1, y + 1, ICON - 3, ICON - 3, 3, Ui.TAB_SEL);
            picture(g, p.id(), x + 1, y + 1, ICON - 3);
            ui.clickable(x, y, ICON, ICON, () -> {
                selected = p.id();
                placeSpot = p.mutation();
                slots = false;
                sideScroll = 0;
            });
            if (hover) g.setComponentTooltipForNextFrame(font, List.of(Component.literal(p.name())), mx, my);
        }
        ui.unclip();
        g.disableScissor();
        ui.scrollbar(g, x0 + COLS * ICON + 1, top, view, rows * ICON, scroll);
    }

    private static int groundColor(String ground) {
        return switch (ground) {
            case "sand" -> 0xFF8A7D55;
            case "soul_sand" -> 0xFF4A382C;
            case "mycelium" -> 0xFF5D5262;
            case "netherrack" -> 0xFF6B2F2F;
            case "end_stone" -> 0xFF87895F;
            default -> 0xFF5A3D25;
        };
    }

    private void grid(GuiGraphicsExtractor g, int mx, int my) {
        boolean[] open = open();
        Layout.Piece[] cells = layout().cells();
        int over = cellAt(mx, my);
        rules(); // brings couldGrow up to date
        for (int i = 0; i < SIZE * SIZE; i++) {
            int x = gridX + i % SIZE * cell, y = gridY + i / SIZE * cell;
            Layout.Piece p = cells[i];
            int color = !open[i] ? 0xFF15151C : p == null ? 0xFF2B2B38 : groundColor(p.plant().ground());
            g.fill(x, y, x + cell - 1, y + cell - 1, color);
            if (!open[i]) { // a small lock-like bar
                g.fill(x + cell / 2 - 3, y + cell / 2 - 1, x + cell / 2 + 3, y + cell / 2 + 1, 0xFF3A3A4A);
            } else if (p == null && !slots && couldGrow[i]) {
                g.fill(x + cell / 2 - 1, y + cell / 2 - 1, x + cell / 2 + 1, y + cell / 2 + 1, Ui.GREEN); // something could grow here
            }
        }
        for (Layout.Piece p : layout().pieces) {
            int size = p.plant().size() * cell, x = gridX + p.x * cell, y = gridY + p.z * cell;
            if (p.grows) {
                boolean good = rules().canGrow(p.plant(), p.x, p.z);
                outline(g, x, y, size - 1, good ? GOLD : Ui.RED);
                picture(g, p.id, x + 1, y + 1, size - 3, 0x90FFFFFF);
            } else {
                if (p.plant().size() > 1) g.fill(x, y, x + size - 1, y + size - 1, groundColor(p.plant().ground()));
                picture(g, p.id, x, y, size - 1);
            }
            if (!fitsOpen(p, open)) outline(g, x, y, size - 1, Ui.RED);
        }
        if (over >= 0) outline(g, gridX + over % SIZE * cell, gridY + over / SIZE * cell, cell - 1, Ui.WHITE);
    }

    private static boolean fitsOpen(Layout.Piece p, boolean[] open) {
        int s = p.plant().size();
        for (int dz = 0; dz < s; dz++) for (int dx = 0; dx < s; dx++) if (!open[(p.z + dz) * SIZE + p.x + dx]) return false;
        return true;
    }

    private static void outline(GuiGraphicsExtractor g, int x, int y, int size, int color) {
        g.fill(x, y, x + size, y + 1, color);
        g.fill(x, y + size - 1, x + size, y + size, color);
        g.fill(x, y, x + 1, y + size, color);
        g.fill(x + size - 1, y, x + size, y + size, color);
    }

    private int cellAt(double mx, double my) {
        if (tab != Tab.PLAN || cell == 0 || mx < gridX || my < gridY || mx >= gridX + cell * SIZE || my >= gridY + cell * SIZE) return -1;
        return (int) ((my - gridY) / cell) * SIZE + (int) ((mx - gridX) / cell);
    }

    /** Text with line breaks inside a box; returns where the next line goes. */
    private int write(GuiGraphicsExtractor g, String s, int x, int right, int y, int color) {
        for (FormattedCharSequence line : ui.wrap(s, right - x)) {
            ui.text(g, line, x, y, color);
            y += ui.lineH();
        }
        return y;
    }

    private void slotInfo(GuiGraphicsExtractor g, int x, int z, int left, int right, int top, int bottom) {
        g.enableScissor(left, top, right, bottom);
        int y = top;
        Layout.Piece p = layout().at(x, z);
        if (!open()[z * SIZE + x]) y = write(g, "This slot is locked.", left, right, y, Ui.RED) + 3;
        if (p != null) {
            Plant plant = p.plant();
            y = write(g, plant.name(), left, right, y, p.grows ? GOLD : Ui.ACCENT);
            y = write(g, (p.grows ? "Kept free, it grows here by itself" : "Placed by you") + " on " + Plant.groundName(plant.ground()), left, right, y, Ui.GRAY) + 3;
            if (p.grows) {
                double chance = rules().chance(plant, p.x, p.z);
                if (chance > 0) y = write(g, percent(chance) + " chance each time the greenhouse grows", left, right, y, Ui.GREEN);
                else y = missing(g, plant, p.x, p.z, left, right, y);
                for (LayoutRules.Sprout s : rules().sprouts(p.x, p.z, plant.ground())) {
                    if (s.plant() != plant) y = write(g, "Could also become " + s.plant().name() + " (" + percent(s.chance()) + ")", left, right, y, BROWN);
                }
                y += 3;
            }
            var effects = rules().effectsOn(p);
            if (!effects.isEmpty()) y = write(g, "Gets from its neighbours:", left, right, y, Ui.GRAY);
            for (String e : effects) y = write(g, Plants.effect(e), left + 4, right, y, bad(e) ? Ui.RED : Ui.GREEN);
        } else {
            y = write(g, "Empty slot", left, right, y, Ui.ACCENT) + 2;
            List<LayoutRules.Sprout> can = rules().sprouts(x, z, null);
            if (can.isEmpty()) {
                Plant plant = Plants.get(selected);
                if (plant.sprouts() && !plant.alone()) y = missing(g, plant, x, z, left, right, y);
                else y = write(g, "No mutation can grow here yet.", left, right, y, Ui.GRAY);
            } else y = write(g, "Can grow here:", left, right, y, Ui.GRAY);
            for (LayoutRules.Sprout s : can) {
                picture(g, s.plant().id(), left, y - 1, 10);
                y = write(g, s.plant().name() + " " + percent(s.chance()), left + 13, right, y, Ui.GREEN);
                y = write(g, "on " + Plant.groundName(s.plant().ground()), left + 13, right, y, Ui.GRAY);
            }
        }
        g.disableScissor();
    }

    private int missing(GuiGraphicsExtractor g, Plant m, int x, int z, int left, int right, int y) {
        y = write(g, m.name() + " still needs around it:", left, right, y, Ui.GRAY);
        if (m.alone()) return write(g, "Nothing at all in the slots around it", left, right, y, Ui.RED);
        if (m.needs().isEmpty()) return write(g, special(m), left, right, y, Ui.RED);
        for (var n : LayoutRules.missing(m, rules().around(x, z, m.size())).entrySet()) {
            picture(g, n.getKey(), left, y - 1, 10);
            y = write(g, n.getValue() + " " + Plants.name(n.getKey()), left + 13, right, y, Ui.RED);
        }
        return y;
    }

    private static String special(Plant m) {
        return switch (m.id()) {
            case "godseed" -> "All 6 good effects reaching an empty 3x3 spot";
            case "shellfruit" -> "Blow up a Turtlellini twice with Blastberries";
            case "jerryflower" -> "Plant a Jerryseed";
            case "lonelily" -> "Nothing at all in the slots around it";
            default -> "";
        };
    }

    private static boolean bad(String effect) { return effect.endsWith("_loss") || effect.equals("water_drain"); }

    private void plantInfo(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        Plant p = Plants.get(selected);
        int y = top;
        picture(g, p.id(), left, y, 18);
        ui.whole(g, p.name(), left + 22, y + 1, right - left - 22, Ui.ACCENT);
        ui.whole(g, Plant.groundName(p.ground()) + (p.size() > 1 ? ", " + p.size() + "x" + p.size() + " slots" : ""), left + 22,
                y + 1 + ui.lineH(), right - left - 22, Ui.GRAY);
        y += 23;
        if (p.mutation()) {
            int half = (right - left - Ui.GAP) / 2;
            ui.chip(g, mx, my, left, y, half, "Free Spot", placeSpot, () -> placeSpot = true);
            ui.chip(g, mx, my, left + half + Ui.GAP, y, half, "Plant", !placeSpot, () -> placeSpot = false);
            y += Ui.CHIP_H + Ui.GAP;
            if (p.sprouts()) {
                ui.chip(g, mx, my, left, y, right - left, "Suggest A Layout", false, () -> suggest(p));
                y += Ui.CHIP_H + 4;
            }
        }
        g.enableScissor(left, y, right, bottom);
        int view = bottom - y;
        int start = y;
        y -= sideScroll;
        if (p.mutation()) {
            y = write(g, "Needs around it:", left, right, y, Ui.GRAY);
            if (p.needs().isEmpty()) y = write(g, special(p), left, right, y, Ui.WHITE);
            for (var n : p.needs().entrySet()) {
                picture(g, n.getKey(), left, y - 1, 10);
                y = write(g, n.getValue() + " " + Plants.name(n.getKey()), left + 13, right, y, Ui.WHITE);
            }
            y = write(g, p.stages() == 0 ? "Ready as soon as it appears" : "Ready after " + p.stages() + " growth stages", left, right, y + 3, Ui.GRAY);
        } else y = write(g, "Click slots to place it. Right-click takes a plant away.", left, right, y, Ui.GRAY);
        List<String> effects = new ArrayList<>(p.good());
        effects.addAll(p.bad());
        if (!effects.isEmpty()) y = write(g, "Gives plants beside it:", left, right, y + 3, Ui.GRAY);
        for (String e : effects) y = write(g, Plants.effect(e), left + 4, right, y, bad(e) ? Ui.RED : Ui.GREEN);
        if (!p.water()) y = write(g, "Needs no water", left, right, y + 3, Ui.GRAY);
        for (String note : p.notes()) y = write(g, note, left, right, y + 4, Ui.LIGHT);
        g.disableScissor();
        sideScroll = Math.max(0, Math.min(y + sideScroll - start - view, sideScroll));
    }

    private void slotHelp(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top) {
        int y = write(g, "Your slots", left, right, top, Ui.ACCENT) + 2;
        y = write(g, "Click the slots you have not unlocked yet, so suggestions only use the others. North is up.", left, right, y, Ui.GRAY) + 4;
        ui.chip(g, mx, my, left, y, right - left, "Unlock All", false, () -> allSlots(true));
        y += Ui.CHIP_H + Ui.GAP;
        ui.chip(g, mx, my, left, y, right - left, "Lock All", false, () -> allSlots(false));
        y += Ui.CHIP_H + Ui.GAP;
        ui.chip(g, mx, my, left, y, right - left, "Done", false, () -> slots = false);
        y += Ui.CHIP_H + 5;
        int n = 0;
        for (boolean b : data.open()) if (b) n++;
        write(g, n + " of 100 unlocked", left, right, y, Ui.WHITE);
    }

    private void allSlots(boolean on) {
        java.util.Arrays.fill(data.open(), on);
        data.changed();
    }

    private void footer(GuiGraphicsExtractor g, int mx, int my, int left, int right, int y) {
        int x = left;
        if (renaming != null) {
            TextBox.draw(g, font, x, y - 1, x + 150, y + 15, renaming, "Name", true, mx, my);
            ui.chip(g, mx, my, x + 154, y, ui.chipWidth("Save"), "Save", false, this::saveName);
            return;
        }
        ui.chip(g, mx, my, x, y, 13, "<", false, () -> open(data.index() - 1));
        ui.chip(g, mx, my, x + 16, y, 92, "", false, () -> renaming = layout().name);
        ui.whole(g, layout().name, x + 20, ui.textY(y, Ui.CHIP_H), 84, Ui.ACCENT);
        ui.chip(g, mx, my, x + 111, y, 13, ">", false, () -> open(data.index() + 1));
        x += 127;
        x = button(g, mx, my, x, y, "New", () -> { data.addEmpty(); reset(); });
        x = button(g, mx, my, x, y, System.currentTimeMillis() < deleteUntil ? "Sure?" : "Delete", this::delete);
        x = button(g, mx, my, x, y, "Turn", () -> change(Layout::turn));
        if (!undo.isEmpty()) x = button(g, mx, my, x, y, "Undo", this::undo);
        x = button(g, mx, my, x, y, "Copy", this::copy);
        x = button(g, mx, my, x, y, "Paste", this::paste);
        int w = ui.chipWidth("My Slots");
        ui.chip(g, mx, my, x, y, w, "My Slots", slots, () -> {
            slots = !slots;
            if (slots && layout().allSlots) toggleAllSlots();
        });
        x += w + Ui.GAP;
        w = ui.chipWidth("All Slots");
        ui.chip(g, mx, my, x, y, w, "All Slots", layout().allSlots, () -> { toggleAllSlots(); slots = false; });
        x += w + 5;
        if (System.currentTimeMillis() < messageUntil && right - x > 30) ui.whole(g, message, x, ui.textY(y, Ui.CHIP_H), right - x, Ui.GREEN);
    }

    private int button(GuiGraphicsExtractor g, int mx, int my, int x, int y, String label, Runnable action) {
        int w = ui.chipWidth(label);
        ui.chip(g, mx, my, x, y, w, label, false, action);
        return x + w + Ui.GAP;
    }

    // ------------------------------------------------------------ changing the layout

    private void toggleAllSlots() {
        layout().allSlots = !layout().allSlots;
        data.changed();
    }

    private void change(java.util.function.Consumer<Layout> edit) {
        Layout before = layout().copy();
        edit.accept(layout());
        undo.push(before);
        while (undo.size() > 60) undo.removeLast();
        edited();
    }

    private void edited() {
        stamp++;
        data.changed();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        layout().pieces = undo.pop().pieces;
        edited();
    }

    /** After going to another layout. */
    private void reset() {
        undo.clear();
        stamp++;
        deleteUntil = 0;
    }

    private void open(int i) {
        data.select(i);
        reset();
    }

    private void delete() {
        if (System.currentTimeMillis() >= deleteUntil && !layout().pieces.isEmpty()) {
            deleteUntil = System.currentTimeMillis() + 3_000;
            return;
        }
        data.deleteCurrent();
        reset();
    }

    private void saveName() {
        layout().name = Layout.cleanName(renaming);
        renaming = null;
        data.changed();
    }

    private void copy() {
        if (Clipboard.copy(layout().code())) say("Copied. Send it to a friend with this mod.");
    }

    private void paste() {
        Layout l = Layout.fromCode(Minecraft.getInstance().keyboardHandler.getClipboard());
        if (l == null) {
            say("No layout code on your clipboard.");
            return;
        }
        data.add(l);
        reset();
        say("Added " + l.name + ".");
    }

    private void suggest(Plant p) {
        Layout l = Suggestions.get(p.id());
        if (l == null) {
            say(Suggestions.known(p.id()) ? p.name() + " does not fit in your slots." : "Still working it out, try again in a moment.");
            return;
        }
        Layout mine = l.copy();
        mine.allSlots = layout().allSlots;
        // the same suggestion twice is not worth two layouts
        for (int i = 0; i < data.layouts().size(); i++) {
            if (data.layouts().get(i).code().equals(mine.code())) {
                open(i);
                return;
            }
        }
        data.add(mine);
        reset();
        say(mine.growing().getOrDefault(p.id(), 0) + " spots for " + p.name() + ".");
    }

    private void press(int button, int c) {
        int x = c % SIZE, z = c / SIZE;
        dragButton = button;
        dragCell = c;
        if (slots) {
            dragOpens = !data.open()[c];
            data.open()[c] = dragOpens;
            data.changed();
            return;
        }
        Plant p = Plants.get(selected);
        boolean spot = placeSpot && p.mutation();
        Layout.Piece here = layout().at(x, z);
        dragPuts = button == InputConstants.MOUSE_BUTTON_LEFT && (here == null || !here.id.equals(selected) || here.grows != spot);
        undo.push(layout().copy());
        while (undo.size() > 60) undo.removeLast();
        paint(x, z);
    }

    private void paint(int x, int z) {
        if (dragPuts) layout().put(selected, x, z, placeSpot && Plants.get(selected).mutation());
        else layout().remove(x, z);
        edited();
    }

    // ------------------------------------------------------------ what to grow

    private void grow(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        rank();
        int x = left;
        for (Sort s : Sort.values()) {
            int w = ui.chipWidth(s.label);
            ui.chip(g, mx, my, x, top, w, s.label, sort == s, () -> { sort = s; scroll = 0; });
            x += w + Ui.GAP;
        }
        int done = Suggestions.done(), total = Suggestions.total();
        if (done < total) ui.textRight(g, "Working out layouts " + done + "/" + total, right, ui.textY(top, Ui.CHIP_H), GOLD);
        top += Ui.CHIP_H + 4;
        int perDay = right - 78, spots = perDay - 84;
        ui.text(g, "Mutation", left + 24, top, Ui.GRAY);
        ui.textRight(g, "Spots", spots, top, Ui.GRAY);
        ui.textRight(g, "Coins a day", perDay, top, Ui.GRAY);
        ui.textRight(g, "Analyzed", right - 10, top, Ui.GRAY);
        top += ui.lineH();
        int foot = ui.lineH() * 2 + 2, view = bottom - foot - top;
        List<Rank> list = sorted();
        scroll = Math.max(0, Math.min(list.size() * ROW - view, scroll));
        g.enableScissor(left, top, right, bottom - foot);
        ui.clip(top, bottom - foot);
        for (int i = 0; i < list.size(); i++) {
            int y = top + i * ROW - scroll;
            if (y + ROW <= top || y >= bottom - foot) continue;
            Rank r = list.get(i);
            Plant p = r.plant();
            boolean hover = mx >= left && mx < right - 7 && my >= Math.max(y, top) && my < Math.min(y + ROW - 2, bottom - foot);
            ui.card(g, left, y, right - left - 7, ROW - 2, hover);
            picture(g, p.id(), left + 3, y + 2, 16);
            Map<String, Integer> lack = lacking(p);
            int nameW = spots - 40 - left - 24, nameY = y + (ROW - 2 - ui.lineH() * 2) / 2 + 1;
            ui.whole(g, p.name(), left + 24, nameY, nameW, Ui.WHITE);
            ui.whole(g, r.spots() == 0 ? done < total && !Suggestions.known(p.id()) ? "Working it out..." : "Does not fit in your slots"
                    : lack.isEmpty() ? "You can grow this now" : "Grow first: " + names(lack), left + 24, nameY + ui.lineH(), nameW,
                    r.spots() == 0 ? Ui.RED : lack.isEmpty() ? Ui.GREEN : Ui.GRAY);
            int ty = ui.textY(y, ROW - 2);
            ui.textRight(g, r.spots() == 0 ? "-" : String.valueOf(r.spots()), spots, ty, Ui.WHITE);
            ui.textRight(g, !r.priced() || r.perDay() <= 0 ? "?" : Text.coins(r.perDay()), perDay, ty, GOLD);
            ui.clickable(left, y, right - left - 7, ROW - 2, () -> {
                selected = p.id();
                placeSpot = true;
                sideScroll = 0;
                if (Suggestions.get(p.id()) != null) {
                    suggest(p);
                    tab = Tab.PLAN;
                    scroll = 0;
                }
            });
            boolean known = data.analyzed().contains(p.id());
            ui.chipTinted(g, mx, my, right - 45, y + 3, 28, known ? "Yes" : "No", known ? Ui.GREEN : Ui.GRAY, () -> {
                if (!data.analyzed().remove(p.id())) data.analyzed().add(p.id());
                data.changed();
            });
        }
        ui.unclip();
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, view, list.size() * ROW, scroll);
        int y = bottom - foot + 3;
        String every = "harvesting every " + Math.round(feature.visit.get()) + "h with " + feature.fortune.display() + " Farming Fortune";
        ui.whole(g, "Click one for its layout. Estimate for a full greenhouse, " + every + ". Change these in the settings.", left + 2, y, right - left - 4, Ui.GRAY);
        ui.whole(g, (ItemPricer.pricesLoaded() ? "It includes the time to regrow the mutations it uses up." : ItemPricer.priceStatus())
                + (data.clock().cycle > 0 ? " Your greenhouse grows every " + Text.duration(data.clock().cycle) + "." : " It assumes growth every 3h until the panel has learned yours."),
                left + 2, y + ui.lineH(), right - left - 4, Ui.GRAY);
    }

    private void rank() {
        long now = System.currentTimeMillis();
        if (now - rankedAt < (rankedDone == Suggestions.done() ? 3_000 : 500)) return;
        rankedAt = now;
        rankedDone = Suggestions.done();
        count();
        double cycle = data.clock().cycle > 0 ? data.clock().cycle / 3_600_000.0 : 3;
        ranks = new MutationRanker(p -> Suggestions.get(p.id()), GreenhousePrices::sell, id -> GreenhousePrices.buy(Plants.get(id)),
                new MutationRanker.Setup(cycle, feature.visit.get(), 1 + feature.fortune.get() / 100)).rank();
    }

    private void count() {
        var player = Minecraft.getInstance().player;
        owned = player == null ? Map.of() : ShoppingListPanel.count(player);
    }

    private List<Rank> sorted() {
        List<Rank> l = new ArrayList<>(ranks);
        switch (sort) {
            case NOW -> l.removeIf(r -> r.spots() == 0 || !lacking(r.plant()).isEmpty());
            case NEW -> l.removeIf(r -> data.analyzed().contains(r.plant().id()));
            case EASY -> l.sort(Comparator.comparingInt((Rank r) -> Plants.tier(r.plant())).thenComparing(r -> -r.perDay()));
            default -> {}
        }
        return l;
    }

    /** Mutations you don't own enough of to make even one spot. */
    private Map<String, Integer> lacking(Plant p) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (var n : p.needs().entrySet()) {
            Plant in = Plants.get(n.getKey());
            int pieces = (n.getValue() + in.size() - 1) / in.size();
            long left = pieces - owned.getOrDefault(in.itemId(), 0L);
            if (in.mutation() && left > 0) m.put(in.id(), (int) left);
        }
        return m;
    }

    private static String names(Map<String, Integer> m) {
        StringBuilder s = new StringBuilder();
        m.forEach((id, n) -> s.append(s.isEmpty() ? "" : ", ").append(n).append(' ').append(Plants.name(id)));
        return s.toString();
    }

    // ------------------------------------------------------------ shopping list

    private record Need(String id, String name, String picture, long need, long have, double each, boolean grow) {
        long missing() { return Math.max(0, need - have); }
    }

    private List<Need> needs() {
        List<Need> out = new ArrayList<>();
        layout().plants().forEach((id, n) -> {
            Plant p = Plants.get(id);
            String item = p.itemId();
            // one lighter is enough for every fire
            long need = id.equals("fire") ? 1 : n;
            SkyBlockItems.Info info = ItemPricer.items().byId(item);
            String name = id.equals("fire") ? "Flint and Steel (" + n + " Fire)" : info == null || p.mutation() ? p.name() : info.name();
            out.add(new Need(item, name, id, need, owned.getOrDefault(item, 0L), GreenhousePrices.buy(p), p.mutation()));
        });
        out.sort(Comparator.comparing((Need n) -> n.missing() == 0).thenComparing(n -> !n.grow()));
        return out;
    }

    private void shop(GuiGraphicsExtractor g, int mx, int my, int left, int right, int top, int bottom) {
        if (System.currentTimeMillis() - rankedAt > 1_000) {
            rankedAt = System.currentTimeMillis();
            rankedDone = -1;
            count();
        }
        List<Need> needs = needs();
        ui.text(g, "For " + layout().name, left + 2, ui.textY(top, Ui.CHIP_H), Ui.WHITE);
        List<Need> buy = needs.stream().filter(n -> n.missing() > 0 && !n.grow()).toList();
        if (!buy.isEmpty()) ui.chipRight(g, mx, my, right, top, "Add Missing To My Shopping List", () -> {
            for (Need n : buy) ItemSearchClient.LIST.add(n.id(), n.name().replaceAll(" \\(.*", ""), n.missing());
            say("Added " + buy.size() + " items. The list shows beside your inventory.");
        });
        top += Ui.CHIP_H + 4;
        int cost = right - 14, miss = cost - 70, have = miss - 50, need = have - 45;
        ui.text(g, "Item", left + 24, top, Ui.GRAY);
        ui.textRight(g, "Need", need, top, Ui.GRAY);
        ui.textRight(g, "Have", have, top, Ui.GRAY);
        ui.textRight(g, "Missing", miss, top, Ui.GRAY);
        ui.textRight(g, "Cost", cost, top, Ui.GRAY);
        top += ui.lineH();
        int foot = ui.lineH() * 3 + 3, view = bottom - foot - top;
        scroll = Math.max(0, Math.min(needs.size() * ROW - view, scroll));
        g.enableScissor(left, top, right, bottom - foot);
        double total = 0;
        for (int i = 0; i < needs.size(); i++) {
            Need n = needs.get(i);
            total += n.grow() ? 0 : n.missing() * n.each();
            int y = top + i * ROW - scroll;
            if (y + ROW <= top || y >= bottom - foot) continue;
            ui.card(g, left, y, right - left - 7, ROW - 2, false);
            picture(g, n.picture(), left + 3, y + 2, 16);
            int ty = ui.textY(y, ROW - 2), color = n.missing() == 0 ? Ui.GREEN : Ui.WHITE;
            ui.whole(g, n.name(), left + 24, ty, need - 40 - left - 24, color);
            ui.textRight(g, Text.count(n.need()), need, ty, Ui.WHITE);
            ui.textRight(g, Text.count(n.have()), have, ty, Ui.GRAY);
            ui.textRight(g, n.missing() == 0 ? "-" : Text.count(n.missing()), miss, ty, n.missing() == 0 ? Ui.GREEN : Ui.RED);
            ui.textRight(g, n.missing() == 0 ? "" : n.grow() ? "Grow it" : n.each() > 0 ? Text.coins(n.each() * n.missing()) : "?", cost, ty,
                    n.grow() ? Ui.ACCENT : GOLD);
        }
        g.disableScissor();
        ui.scrollbar(g, right - 4, top, view, needs.size() * ROW, scroll);
        int y = bottom - foot + 3;
        if (needs.isEmpty()) write(g, "This layout is empty. Place some plants in the Planner, or click a mutation under What To Grow.", left + 2, right - 4, top + 4, Ui.GRAY);
        StringBuilder ground = new StringBuilder();
        layout().grounds().forEach((id, n) -> ground.append(ground.isEmpty() ? "Ground: " : ", ").append(n).append(' ').append(Plant.groundName(id)));
        ui.whole(g, ground.toString(), left + 2, y, right - left - 4, BROWN);
        ui.whole(g, "To buy: " + Text.coins(total) + " coins at instant buy prices.", left + 2, y + ui.lineH(), right - left - 4, GOLD);
        ui.whole(g, System.currentTimeMillis() < messageUntil ? message : "Have counts your inventory and what Item Search has seen in your storage and sacks.",
                left + 2, y + ui.lineH() * 2, right - left - 4, System.currentTimeMillis() < messageUntil ? Ui.GREEN : Ui.GRAY);
    }

    private static String percent(double p) {
        return String.format(Locale.ROOT, p * 100 >= 10 || p * 100 == Math.rint(p * 100) ? "%.0f%%" : "%.1f%%", p * 100);
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int button = event.button();
        boolean leftButton = button == InputConstants.MOUSE_BUTTON_LEFT;
        int c = cellAt(event.x(), event.y());
        if (renaming != null && !(event.y() > gridY + cell * SIZE)) saveName();
        if (c >= 0 && (leftButton || button == InputConstants.MOUSE_BUTTON_RIGHT)) {
            press(button, c);
            return true;
        }
        if (leftButton && ui.click(event.x(), event.y())) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        int c = cellAt(event.x(), event.y());
        if (dragButton >= 0 && c >= 0 && c != dragCell) {
            dragCell = c;
            if (slots) {
                data.open()[c] = dragOpens;
                data.changed();
            } else if (!dragPuts || Plants.get(selected).size() == 1) paint(c % SIZE, c / SIZE);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragButton = -1;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        int by = (int) (scrollY * 18);
        if (tab == Tab.PLAN && mx > gridX) sideScroll = Math.max(0, sideScroll - by);
        else scroll -= by;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (renaming != null) {
            if (key == InputConstants.KEY_BACKSPACE) {
                if (!renaming.isEmpty()) renaming = renaming.substring(0, renaming.length() - 1);
                return true;
            }
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                saveName();
                return true;
            }
            if (key == InputConstants.KEY_ESCAPE) {
                renaming = null;
                return true;
            }
        } else if (tab == Tab.PLAN && key == InputConstants.KEY_Z && Minecraft.getInstance().hasControlDown()) {
            undo();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        int cp = event.codepoint();
        if (renaming == null || cp < 32 || cp == 127) return super.charTyped(event);
        if (renaming.length() < 24) renaming += new String(Character.toChars(cp));
        return true;
    }
}
