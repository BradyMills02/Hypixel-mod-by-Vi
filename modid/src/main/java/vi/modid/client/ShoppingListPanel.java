package vi.modid.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import vi.modid.bazaar.BazaarItems;
import vi.modid.client.gui.Rounded;
import vi.modid.client.gui.Ui;
import vi.modid.itemsearch.ItemIndex;
import vi.modid.itemsearch.ItemStacks;
import vi.modid.itemsearch.ShoppingList;
import vi.modid.itemsearch.ShoppingListFeature;
import vi.modid.mixin.AbstractContainerScreenAccessor;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The shopping list, on the left of any open inventory or container. */
public final class ShoppingListPanel {
    private static final long RECOUNT_MS = 500;

    private static ShoppingListFeature feature;
    private static final Ui ui = new Ui();
    private static Map<String, Long> have = Map.of();
    private static long countedAt;
    // where it was drawn last, so clicks and scrolling on it can be kept from the slots
    private static int x, y, w, h, scroll;
    private static boolean shown, swallowRelease;

    private ShoppingListPanel() {}

    public static void register(ShoppingListFeature f) {
        feature = f;
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> menu)) return;
            shown = false;
            countedAt = 0;
            ScreenEvents.afterExtract(screen).register((s, g, mx, my, delta) -> draw(menu, g, mx, my));
            ScreenMouseEvents.allowMouseClick(screen).register((s, ev) -> {
                swallowRelease = over(ev.x(), ev.y());
                if (swallowRelease && ev.button() == InputConstants.MOUSE_BUTTON_LEFT) ui.click(ev.x(), ev.y());
                return !swallowRelease;
            });
            // the release too: with an item on the cursor, letting go outside the menu would throw it
            ScreenMouseEvents.allowMouseRelease(screen).register((s, ev) -> {
                boolean swallow = swallowRelease;
                swallowRelease = false;
                return !swallow;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, sx, sy) -> {
                if (!over(mx, my)) return true;
                scroll -= (int) Math.signum(sy);
                return false;
            });
        });
    }

    private static boolean over(double mx, double my) {
        return shown && mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static void draw(AbstractContainerScreen<?> menu, GuiGraphicsExtractor g, int mx, int my) {
        List<ShoppingList.Entry> list = ItemSearchClient.LIST.entries();
        Player player = Minecraft.getInstance().player;
        shown = !list.isEmpty() && player != null && feature.isEnabled() && ItemSearchClient.onSkyBlock()
                && menu instanceof AbstractContainerScreenAccessor;
        if (!shown) return;
        long now = System.currentTimeMillis();
        if (now - countedAt >= RECOUNT_MS) {
            countedAt = now;
            have = count(player);
            ItemPricer.tickShared(); // so Bazaar names are known to be clickable
        }
        AbstractContainerScreenAccessor box = (AbstractContainerScreenAccessor) menu;
        // no room beside a menu in a tiny window: leave its slots alone
        if (box.modbyvi$getLeftPos() < 100) {
            shown = false;
            return;
        }
        ui.begin();
        int screenH = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        x = 4;
        w = Math.max(92, Math.min(150, box.modbyvi$getLeftPos() - 8));
        int rowH = ui.lineH() + Ui.CHIP_H + 4, head = ui.lineH() + 8;
        int fit = Math.max(1, (screenH - 8 - head - 4) / rowH);
        int rows = Math.min(Math.min(fit, 8), list.size()); // the rest scroll; long lists were slow to draw
        scroll = Math.max(0, Math.min(list.size() - rows, scroll));
        h = head + rows * rowH + 4;
        y = Math.max(4, Math.min(box.modbyvi$getTopPos(), screenH - h - 4));

        g.nextStratum();
        ui.panel(g, x, y, w, h);
        ui.text(g, "Shopping List", x + 6, y + 5, Ui.ACCENT);
        if (rows < list.size()) ui.textRight(g, (scroll + 1) + "-" + (scroll + rows) + " of " + list.size(), x + w - 6, y + 5, Ui.GRAY);

        int by = Minecraft.getInstance().hasShiftDown() ? 64 : 1;
        int rowY = y + head;
        for (ShoppingList.Entry e : List.copyOf(list.subList(scroll, scroll + rows))) {
            long n = have.getOrDefault(e.key, 0L);
            boolean done = n >= e.amount;
            boolean bazaar = ItemPricer.bazaar().ids().contains(e.key);
            boolean hover = bazaar && mx >= x + 3 && mx < x + w - 3 && my >= rowY && my < rowY + ui.lineH();
            Rounded.fill(g, x + 3, rowY, w - 6, rowH - 2, 4, Ui.CARD);
            ui.whole(g, e.name, x + 6, rowY + 2, w - 12, done ? Ui.GREEN : hover ? Ui.ACCENT : Ui.WHITE);
            if (bazaar) ui.clickable(x + 3, rowY, w - 6, ui.lineH() + 1, () -> openBazaar(e));
            int cy = rowY + ui.lineH() + 1, right = x + w - 5;
            ui.chipTinted(g, mx, my, right - 13, cy, 13, "x", Ui.RED, () -> ItemSearchClient.LIST.remove(e));
            ui.chip(g, mx, my, right - 28, cy, 13, "+", false, () -> ItemSearchClient.LIST.change(e, by));
            ui.chip(g, mx, my, right - 43, cy, 13, "-", false, () -> ItemSearchClient.LIST.change(e, -by));
            ui.whole(g, Text.count(n) + "/" + Text.count(e.amount), x + 6, ui.textY(cy, Ui.CHIP_H), w - 56,
                    done ? Ui.GREEN : Ui.GRAY);
            rowY += rowH;
        }
    }

    /** One command for your one click. */
    private static void openBazaar(ShoppingList.Entry e) {
        Player player = Minecraft.getInstance().player;
        if (player == null) return;
        String name = BazaarItems.name(e.key).replace(" (Enchanted Book)", "");
        Minecraft.getInstance().player.connection.sendCommand("bz " + name);
    }

    /** Inventory and armor read now, everything else from what Item Search remembers. */
    private static Map<String, Long> count(Player player) {
        Map<String, Long> m = new HashMap<>(ItemSearchClient.INDEX.storedCounts(ItemStacks::idByName));
        Inventory inv = player.getInventory();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) add(m, inv.getItem(i));
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) add(m, player.getItemBySlot(slot));
        return m;
    }

    private static void add(Map<String, Long> m, ItemStack stack) {
        ItemIndex.Item item = ItemStacks.read(stack, stack.getCount());
        if (item == null) return;
        String key = item.key;
        if (key.startsWith(ItemIndex.NAME_PREFIX)) {
            String id = ItemStacks.idByName(item.name);
            if (id != null) key = id;
        }
        m.merge(key, item.count, Long::sum);
    }
}
