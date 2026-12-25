/*
 * Adapted from IQ Addons (github.com/pehenrii/IQ), utils/ChestProfitUtil.java and events/dispatcher/detector/
 * ChestInteractionDetector.java, Apache License 2.0. Changed for Mod by Vi: only reads the menu every tick
 * (no click events), book and shard ids from the item itself.
 */
package vi.modid.kuudra;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.entity.player.Inventory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.hunting.ShardData;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/** Looks at an open Kuudra reward chest menu. It never clicks anything. */
final class KuudraChestReader {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final int FIRST_LOOT = 9, LAST_LOOT = 17, BUY = 31, INFO = 49, REROLL = 50, SHARD_REROLL = 51;

    final KuudraChestLogic.State state = new KuudraChestLogic.State();
    private String lastLogged = "";

    /** Call every tick, true while a Kuudra chest menu is open. onReroll gets each reroll just made (the chest as type and tier, true = chest reroll). */
    boolean tick(Minecraft mc, boolean debug, BiConsumer<KuudraChestLogic.Chest, Boolean> onReroll) {
        long now = System.currentTimeMillis();
        KuudraChestLogic.Type type = null;
        String title = "";
        boolean otherMenu = false;
        List<Slot> slots = List.of();
        if (mc.gui.screen() instanceof AbstractContainerScreen<?> cs) {
            title = Text.strip(cs.getTitle().getString());
            type = KuudraChestLogic.typeOfTitle(title);
            slots = cs.getMenu().slots;
            otherMenu = type == null;
        }
        // the chest itself must reach slot 51, not just the player's own inventory below it
        if (type == null || slots.size() <= SHARD_REROLL || slots.get(SHARD_REROLL).container instanceof Inventory) {
            if (otherMenu) state.left();
            else state.closed(now);
            return false;
        }
        String tier = KuudraChestLogic.tierOf(Text.lore(slots.get(INFO).getItem()));
        KuudraChestLogic.Chest chest = new KuudraChestLogic.Chest(type, tier, loot(slots), now);
        for (boolean kismet : state.menu(type, used(slots.get(REROLL).getItem(), "rerolled this chest", "already rerolled a chest"),
                used(slots.get(SHARD_REROLL).getItem(), "rerolled this shard"))) {
            onReroll.accept(chest, kismet);
        }
        ItemStack buy = slots.get(BUY).getItem();
        boolean opened = String.join(" ", Text.lore(buy)).toLowerCase(Locale.ROOT).contains("already opened");
        if (!buy.isEmpty() && !opened && !chest.items().isEmpty()) state.seen(chest);
        if (debug) log(title, tier, slots);
        return true;
    }

    /** null = no reroll button seen. */
    private static Boolean used(ItemStack button, String... phrases) {
        if (!Text.name(button).toLowerCase(Locale.ROOT).contains("reroll")) return null;
        String lore = String.join(" ", Text.lore(button)).toLowerCase(Locale.ROOT);
        return java.util.Arrays.stream(phrases).anyMatch(lore::contains);
    }

    private static List<KuudraChestLogic.Item> loot(List<Slot> slots) {
        List<KuudraChestLogic.Item> out = new ArrayList<>();
        for (int i = FIRST_LOOT; i <= LAST_LOOT; i++) {
            ItemStack stack = slots.get(i).getItem();
            String name = Text.name(stack);
            if (name.isEmpty()) continue; // empty slot or filler pane
            KuudraChestLogic.Item item = KuudraChestLogic.parseName("", name, stack.getCount());
            out.add(new KuudraChestLogic.Item(idOf(stack, item.name()), item.name(), item.count()));
        }
        return out;
    }

    private static String idOf(ItemStack stack, String name) {
        if (name.endsWith(" Shard")) {
            ShardData.Shard s = ShardData.get().byName(name);
            return s != null ? s.bazaarId
                    : "SHARD_" + name.substring(0, name.length() - 6).toUpperCase(Locale.ROOT).replace(' ', '_');
        }
        String id = Text.skyblockId(stack);
        if (id.equals("ENCHANTED_BOOK")) {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            CompoundTag enchants = data == null ? null : data.copyTag().getCompound("enchantments").orElse(null);
            if (enchants != null && !enchants.isEmpty()) {
                // several enchants are all listed, the price is that of the best one
                return enchants.keySet().stream()
                        .map(e -> "ENCHANTMENT_" + e.toUpperCase(Locale.ROOT) + "_" + enchants.getIntOr(e, 0))
                        .collect(Collectors.joining("|"));
            }
        }
        return id.isEmpty() ? ItemPricer.idFor(name) : id;
    }

    private void log(String title, String tier, List<Slot> slots) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i <= SHARD_REROLL; i++) {
            String name = Text.name(slots.get(i).getItem());
            if (!name.isEmpty()) b.append("\n  ").append(i).append(" '").append(name).append('\'');
        }
        String text = "[kuudra chest] '" + title + "' tier " + tier + b;
        if (text.equals(lastLogged)) return;
        lastLogged = text;
        LOGGER.info(text);
        LOGGER.info("[kuudra chest] loot: {}", loot(slots));
        LOGGER.info("[kuudra chest] buy {} | info {} | reroll {} | shard {}", Text.lore(slots.get(BUY).getItem()),
                Text.lore(slots.get(INFO).getItem()), Text.lore(slots.get(REROLL).getItem()),
                Text.lore(slots.get(SHARD_REROLL).getItem()));
    }
}
