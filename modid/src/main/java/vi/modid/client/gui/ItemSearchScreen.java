package vi.modid.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.client.ItemSearchClient;
import vi.modid.core.ConfigManager;
import vi.modid.core.Setting;
import vi.modid.itemsearch.ItemIndex;
import vi.modid.itemsearch.ItemStacks;
import vi.modid.itemsearch.SearchSorting;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Every item the mod has seen, as a grid of slots with tabs, sorting and search.
 *
 * <p>Layout and behaviour adapted from SkyOcean's ItemSearchScreen.kt, SortModes.kt and SearchCategory.kt (MIT licence,
 * see assets/modbyvi/itemsearch/SKYOCEAN_LICENSE.txt), drawn with vanilla sprites. Unlike SkyOcean it never runs a
 * command: clicking only lights the item up, the player opens the place. Everything is greys and white, names included.
 */
public class ItemSearchScreen extends Screen {
    private static final int HEADER = 26, CELL = 20, TAB = 20, MENU_ROW = 12, MAX_PLACES = 8;
    private static final long OLD_MS = 30 * 60_000;
    private static final Identifier PANEL = Identifier.withDefaultNamespace("recipe_book/overlay_recipe"),
            DARK = Identifier.withDefaultNamespace("popup/background"),
            BUTTON = Identifier.withDefaultNamespace("widget/button"),
            BUTTON_HOVER = Identifier.withDefaultNamespace("widget/button_highlighted");

    private enum Category {
        ALL("All", new ItemStack(Items.COMPASS)),
        STORAGE("Storage", new ItemStack(Items.ENDER_CHEST), ItemIndex.Kind.ENDER_CHEST, ItemIndex.Kind.BACKPACK),
        SACKS("Sacks", new ItemStack(Items.BUNDLE), ItemIndex.Kind.SACK),
        ISLAND("Island Chests", new ItemStack(Items.CHEST), ItemIndex.Kind.CHEST);

        final String label;
        final ItemStack icon;
        final List<ItemIndex.Kind> kinds; // none: everything

        Category(String label, ItemStack icon, ItemIndex.Kind... kinds) {
            this.label = label;
            this.icon = icon;
            this.kinds = List.of(kinds);
        }

        boolean has(ItemIndex.Kind kind) { return kinds.isEmpty() || kinds.contains(kind); }
    }

    /** One slot of the grid. */
    private record Cell(ItemIndex.Item item, ItemStack icon, List<ItemIndex.Hit> hits, SearchSorting.Sortable sort) {}

    /** One line of the right click menu; run is null for the heading. */
    private record Option(String label, Runnable run) {}

    // like SkyOcean, the sort order is kept between openings, the search and tab are not
    private static SearchSorting.Mode sort = SearchSorting.Mode.AMOUNT;
    private static boolean ascending = true;

    private Category category = Category.ALL;
    private String query = "";
    private List<Cell> cells = List.of();
    private double totalValue;
    private long builtAt, builtFor = -1;

    private EditBox search;
    private boolean sortOpen, dragging;
    private List<Option> menu;
    private int menuX, menuY, menuW;
    private int scroll;

    // the window, the grid inside it
    private int wx, wy, w, h, cols, rows, gridX, gridY, viewY, viewH;

    public ItemSearchScreen() {
        super(Component.literal("Item Search"));
    }

    @Override
    protected void init() {
        w = Math.max(width / 3, 100) + 50;
        h = Math.max(height / 3, 100) + 50;
        wx = (width - w) / 2;
        wy = (height - h) / 2;
        cols = (w - 18) / CELL;
        viewY = wy + HEADER;
        viewH = h - HEADER - 3;
        rows = (viewH - 8) / CELL;
        gridX = wx + 4 + (w - 10 - (cols * CELL + 8)) / 2 + 4;
        gridY = viewY + (viewH - rows * CELL) / 2;
        int boxW = Math.min(100, w - 134);
        search = new EditBox(font, wx + w - 3 - boxW, wy + 3, boxW, 20, Component.literal("Search"));
        search.setMaxLength(40);
        search.setValue(query);
        search.setResponder(q -> {
            query = q;
            scroll = 0;
            builtFor = -1;
        });
        addRenderableWidget(search);
        setInitialFocus(search);
        menu = null;
        sortOpen = false;
        builtFor = -1;
    }

    // ------------------------------------------------------------ items

    private static Setting.Choice priceSource() { return ItemSearchClient.feature().priceSource; }

    /** Coins for one with the chosen price source, 0 if not known. Auction items have no price here. */
    private static double price(String key) {
        String source = priceSource().get();
        if (!source.startsWith("NPC")) {
            boolean sellOffer = source.endsWith("Offer");
            if (ItemPricer.bazaar().hasPrice(key, sellOffer)) return ItemPricer.bazaar().price(key, sellOffer);
        }
        var info = ItemPricer.items().byId(key);
        return info == null ? 0 : info.npcPrice();
    }

    private void refresh() {
        ItemPricer.tickShared();
        long version = ItemSearchClient.INDEX.version();
        long now = System.currentTimeMillis();
        // names and prices arrive later, so look again now and then
        if (version == builtFor && now - builtAt < 2_000) return;
        builtFor = version;
        builtAt = now;
        List<Cell> out = new ArrayList<>();
        totalValue = 0;
        for (ItemIndex.Found f : ItemSearchClient.INDEX.search("", ItemStacks::idByName)) {
            List<ItemIndex.Hit> hits = f.hits().stream().filter(x -> category.has(x.place().kind)).toList();
            ItemIndex.Item item = f.item();
            if (hits.isEmpty() || !SearchSorting.matches(query, item.name, item.lore)) continue;
            long count = hits.stream().mapToLong(ItemIndex.Hit::count).sum();
            double price = price(item.key) * count;
            totalValue += price;
            var info = ItemPricer.items().byId(item.key);
            String tier = item.key.startsWith("PET_") ? item.key.substring(item.key.lastIndexOf('_') + 1)
                    : info == null ? null : info.tier();
            if (tier != null && item.key.endsWith("_VERY_SPECIAL")) tier = "VERY_SPECIAL";
            out.add(new Cell(item, ItemStacks.icon(item.key, item.icon, item.skin), hits,
                    new SearchSorting.Sortable(item.name, count, SearchSorting.rarity(item.lore, tier), price)));
        }
        Comparator<SearchSorting.Sortable> order = sort.comparator(ascending);
        out.sort(Comparator.comparing(Cell::sort, order));
        cells = out;
    }

    private void rebuild() {
        scroll = 0;
        builtFor = -1;
    }

    private int totalRows() { return Math.max(rows, (cells.size() + cols - 1) / cols); }

    private int maxScroll() { return (totalRows() - rows) * CELL; }

    // ------------------------------------------------------------ drawing

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractBackground(g, mx, my, partialTick);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, PANEL, wx, wy, w, h);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, DARK, wx, wy, w, HEADER);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        refresh();
        super.extractRenderState(g, mx, my, partialTick); // background and search box
        // drawn here because the box's own hint hides while you can type, which is always
        if (query.isEmpty()) g.text(font, "Search...", search.getX() + 10, search.getY() + 6, 0xFF808080);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        boolean popup = menu != null || sortOpen;
        int hx = popup ? -1 : mx, hy = popup ? -1 : my; // nothing under a popup lights up
        List<Component> tip = null;

        // sort: which order, and which way round
        button(g, wx + 3, wy + 3, 80, sort.label, hx, hy, false);
        button(g, wx + 83, wy + 3, 20, "", hx, hy, false);
        chevron(g, wx + 93, wy + 13, ascending);

        // total value
        int px = search.getX() - 22;
        if (px >= wx + 104) {
            button(g, px, wy + 3, 20, "$", hx, hy, false);
            if (in(hx, hy, px, wy + 3, 20, 20)) {
                tip = List.of(grey("Total Value: (" + priceSource().get() + ")"), white(Text.coins(totalValue)),
                        Component.empty(), grey("Click to change the price source."));
            }
        }

        // tabs down the left side
        for (Category c : Category.values()) {
            int y = viewY + c.ordinal() * TAB;
            button(g, wx - TAB, y, TAB, "", hx, hy, c == category);
            g.item(c.icon, wx - TAB + 2, y + 2);
            if (in(hx, hy, wx - TAB, y, TAB, TAB)) tip = List.of(Component.literal(c.label));
        }

        // the grid
        g.enableScissor(wx + 2, viewY, wx + w - 2, viewY + viewH);
        int gw = cols * CELL, gh = totalRows() * CELL, top = gridY - scroll;
        g.blitSprite(RenderPipelines.GUI_TEXTURED, PANEL, gridX - 4, top - 4, gw + 8, gh + 8);
        int hovered = -1;
        boolean overView = in(hx, hy, wx, viewY, w, viewH);
        for (int i = 0, n = totalRows() * cols; i < n; i++) {
            int x = gridX + i % cols * CELL, y = top + i / cols * CELL;
            if (y + CELL <= viewY || y >= viewY + viewH) continue;
            slot(g, x, y);
            boolean over = overView && in(hx, hy, x, y, CELL, CELL);
            if (i < cells.size()) {
                Cell c = cells.get(i);
                g.item(c.icon(), x + 2, y + 2);
                long count = c.sort().count();
                if (count > 1) g.itemDecorations(font, c.icon(), x + 2, y + 2, SearchSorting.shortCount(count));
                if (over) hovered = i;
            }
            if (over) g.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0x80FFFFFF);
        }
        g.disableScissor();
        if (cells.isEmpty()) {
            String text = !query.isBlank() ? "Nothing matches" : "Open your storage and sacks once";
            g.nextStratum();
            g.centeredText(font, text, gridX + gw / 2, gridY + rows * CELL / 2 - 4, 0xFFFFFFFF);
        }
        scrollbar(g);
        if (hovered >= 0) tip = tooltip(cells.get(hovered));

        if (sortOpen) {
            g.nextStratum();
            for (SearchSorting.Mode m : SearchSorting.Mode.values()) {
                button(g, wx + 3, wy + 23 + m.ordinal() * 20, 80, m.label, mx, my, m == sort);
            }
        }
        if (menu != null) drawMenu(g, mx, my);
        if (tip != null && !popup && !dragging) g.setComponentTooltipForNextFrame(font, tip, mx, my);
    }

    private void button(GuiGraphicsExtractor g, int x, int y, int bw, String label, int mx, int my, boolean selected) {
        g.blitSprite(RenderPipelines.GUI_TEXTURED, selected || in(mx, my, x, y, bw, 20) ? BUTTON_HOVER : BUTTON, x, y, bw, 20);
        if (!label.isEmpty()) g.centeredText(font, label, x + bw / 2, y + 6, 0xFFFFFFFF);
    }

    /** A small arrow head centred on x, y: up for ascending. */
    private static void chevron(GuiGraphicsExtractor g, int x, int y, boolean up) {
        for (int i = 0; i < 4; i++) {
            int row = up ? y - 3 + i : y + 2 - i;
            g.fill(x - i - 1, row, x - i + 1, row + 2, 0xFFFFFFFF);
            g.fill(x + i - 1, row, x + i + 1, row + 2, 0xFFFFFFFF);
        }
    }

    /** A vanilla inventory slot, a touch bigger. */
    private static void slot(GuiGraphicsExtractor g, int x, int y) {
        g.fill(x, y, x + CELL, y + CELL, 0xFF8B8B8B);
        g.fill(x, y, x + CELL - 1, y + 1, 0xFF373737);
        g.fill(x, y, x + 1, y + CELL - 1, 0xFF373737);
        g.fill(x + 1, y + CELL - 1, x + CELL, y + CELL, 0xFFFFFFFF);
        g.fill(x + CELL - 1, y + 1, x + CELL, y + CELL, 0xFFFFFFFF);
    }

    /** Always shown: a sunken track with a raised grip, in the inventory's greys. */
    private void scrollbar(GuiGraphicsExtractor g) {
        int x = wx + w - 9, thumb = thumbHeight();
        int y = maxScroll() == 0 ? viewY : viewY + (viewH - thumb) * scroll / maxScroll();
        g.fill(x, viewY, x + 6, viewY + viewH, 0xFF373737);
        g.fill(x, y, x + 6, y + thumb, 0xFF555555);
        g.fill(x, y, x + 5, y + thumb - 1, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 5, y + thumb - 1, 0xFFC6C6C6);
    }

    private int thumbHeight() { return Math.max(12, viewH * rows / totalRows()); }

    private void dragTo(double my) {
        int room = viewH - thumbHeight();
        if (room <= 0) return;
        scroll = (int) Math.max(0, Math.min(maxScroll(), (my - viewY - thumbHeight() / 2.0) * maxScroll() / room));
    }

    private static Component grey(String text) { return Component.literal(text).withStyle(ChatFormatting.GRAY); }

    private static Component white(String text) { return Component.literal(text).withStyle(ChatFormatting.WHITE); }

    private static Component dim(String text) { return Component.literal(text).withStyle(ChatFormatting.DARK_GRAY); }

    /** The item as it was last seen, how many, and where. Colour codes are dropped: names and lore show plain. */
    private List<Component> tooltip(Cell c) {
        ItemIndex.Item item = c.item();
        List<Component> out = new ArrayList<>();
        // the styled name is the stack's own; the plain one is kept when the game's name was swapped for the item list's
        String own = item.styled == null ? "" : Text.strip(item.styled);
        out.add(white(own.contains(item.name) ? own : item.name));
        if (item.lore != null) for (String l : item.lore) out.add(grey(Text.strip(l)));
        out.add(Component.empty());
        long count = c.sort().count();
        if (sort == SearchSorting.Mode.AMOUNT) {
            out.add(grey("Amount: " + Text.count(count)));
            out.add(Component.empty());
        } else if (sort == SearchSorting.Mode.PRICE) {
            if (c.sort().price() > 0) {
                if (count > 1) out.add(grey("Avg. Price Per: " + Text.coins(c.sort().price() / count)));
                out.add(grey("Total Price: " + Text.coins(c.sort().price())));
            } else {
                out.add(grey("No price known"));
            }
            out.add(Component.empty());
        }

        long now = System.currentTimeMillis();
        long silent = now - ItemSearchClient.INDEX.lastSackMessage();
        boolean partial = false, old = false;
        int shown = 0;
        for (ItemIndex.Hit hit : c.hits()) {
            ItemIndex.Place p = hit.place();
            if (p.kind == ItemIndex.Kind.SACK) {
                partial |= p.partial || p.unsure;
                old |= silent > OLD_MS && now - p.seen > OLD_MS;
            }
            if (shown++ >= MAX_PLACES) continue;
            String note = p.partial ? " (partial)" : p.unsure ? " (may be off)" : "";
            out.add(grey(p.label + note + ": " + Text.count(hit.count())).copy()
                    .append(dim("  " + (p.live() ? "now" : ago(now - p.seen)))));
        }
        if (shown > MAX_PLACES) out.add(dim("and " + (shown - MAX_PLACES) + " more places"));
        if (old) out.add(white("Old sack counts? Turn on Sack Notifications."));
        else if (partial) out.add(white("Partial: open the sack once for the full count."));
        out.add(white("Click to highlight!"));
        out.add(white("Shift-click to add to shopping list"));
        out.add(dim("Right-click for one place or to forget"));
        return out;
    }

    static String ago(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return "just now";
        if (s < 3600) return s / 60 + "m ago";
        if (s < 86_400) return s / 3600 + "h ago";
        return s / 86_400 + "d ago";
    }

    // ------------------------------------------------------------ actions

    private void highlight(ItemIndex.Item item, List<ItemIndex.Hit> hits) {
        onClose();
        ItemSearchClient.show(item, hits);
    }

    private void addToList(ItemIndex.Item item) {
        Minecraft.getInstance().setScreenAndShow(new ShoppingAddScreen(this, item));
    }

    private void openMenu(Cell c, int mx, int my) {
        ItemIndex.Item item = c.item();
        List<Option> out = new ArrayList<>();
        out.add(new Option(item.name, null));
        out.add(new Option("Add to shopping list", () -> addToList(item)));
        List<ItemIndex.Hit> hits = c.hits().subList(0, Math.min(MAX_PLACES, c.hits().size()));
        for (ItemIndex.Hit hit : hits) {
            String name = hit.place().label.toLowerCase(Locale.ROOT).startsWith("chest at") ? "chest" : hit.place().label;
            out.add(new Option("Highlight " + name + " (" + Text.count(hit.count()) + ")",
                    () -> highlight(item, List.of(hit))));
        }
        for (ItemIndex.Hit hit : hits) {
            if (hit.place().live()) continue; // read fresh every second, so forgetting does nothing
            out.add(new Option("Forget " + hit.place().label,
                    () -> ItemSearchClient.INDEX.forget(hit.placeId())));
        }
        menu = out;
        menuW = out.stream().mapToInt(o -> font.width(o.label())).max().orElse(0) + 10;
        menuX = Math.max(2, Math.min(mx, width - menuW - 2));
        menuY = Math.max(2, Math.min(my, height - out.size() * MENU_ROW - 6));
    }

    private void drawMenu(GuiGraphicsExtractor g, int mx, int my) {
        g.nextStratum();
        g.blitSprite(RenderPipelines.GUI_TEXTURED, DARK, menuX, menuY, menuW, menu.size() * MENU_ROW + 6);
        for (int i = 0; i < menu.size(); i++) {
            Option o = menu.get(i);
            int y = menuY + 3 + i * MENU_ROW;
            if (o.run() != null && in(mx, my, menuX + 2, y, menuW - 4, MENU_ROW)) {
                g.fill(menuX + 2, y, menuX + menuW - 2, y + MENU_ROW, 0x50FFFFFF);
            }
            g.text(font, o.label(), menuX + 5, y + 2, o.run() == null ? 0xFFFFFFFF : 0xFFD0D0D0);
        }
    }

    // ------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (menu != null) {
            List<Option> open = menu;
            menu = null;
            int i = (int) Math.floor((my - menuY - 3) / MENU_ROW);
            if (left && mx >= menuX && mx < menuX + menuW && i >= 0 && i < open.size() && open.get(i).run() != null) {
                click();
                open.get(i).run().run();
            }
            return true;
        }
        if (sortOpen) {
            sortOpen = false;
            for (SearchSorting.Mode m : SearchSorting.Mode.values()) {
                if (left && in(mx, my, wx + 3, wy + 23 + m.ordinal() * 20, 80, 20)) {
                    click();
                    sort = m;
                    rebuild();
                }
            }
            return true;
        }
        if (right && search.isMouseOver(mx, my)) {
            search.setValue("");
            setFocused(search);
            return true;
        }
        if (left && in(mx, my, wx + 3, wy + 3, 80, 20)) {
            click();
            sortOpen = true;
            return true;
        }
        if (left && in(mx, my, wx + 83, wy + 3, 20, 20)) {
            click();
            ascending = !ascending;
            rebuild();
            return true;
        }
        if (left && search.getX() - 22 >= wx + 104 && in(mx, my, search.getX() - 22, wy + 3, 20, 20)) {
            click();
            priceSource().cycle();
            ConfigManager.save();
            builtFor = -1;
            return true;
        }
        for (Category c : Category.values()) {
            if (left && in(mx, my, wx - TAB, viewY + c.ordinal() * TAB, TAB, TAB)) {
                click();
                category = c;
                rebuild();
                return true;
            }
        }
        if (left && in(mx, my, wx + w - 9, viewY, 6, viewH)) {
            dragging = true;
            dragTo(my);
            return true;
        }
        if ((left || right) && in(mx, my, gridX, viewY, cols * CELL, viewH) && my >= gridY - scroll) {
            int i = (int) ((my - gridY + scroll) / CELL) * cols + (int) ((mx - gridX) / CELL);
            if (i < cells.size()) {
                click();
                Cell c = cells.get(i);
                if (right) openMenu(c, (int) mx, (int) my);
                else if (Minecraft.getInstance().hasShiftDown()) addToList(c.item());
                else highlight(c.item(), c.hits());
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return super.mouseDragged(event, dx, dy);
        dragTo(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        menu = null;
        scroll = (int) Math.max(0, Math.min(maxScroll(), scroll - scrollY * CELL));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE && (menu != null || sortOpen)) {
            menu = null;
            sortOpen = false;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void removed() {
        ItemSearchClient.INDEX.flush(System.currentTimeMillis(), true);
        super.removed();
    }
}
