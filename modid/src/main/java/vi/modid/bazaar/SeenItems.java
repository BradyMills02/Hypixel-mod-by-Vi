package vi.modid.bazaar;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.mining.BazaarPrices;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Remembers how real SkyBlock items look (inventory and open menus), by SkyBlock id, so Bazaar icons can be
 * exactly what texture packs expect. Only the parts that change the look are kept. Game thread only.
 */
public final class SeenItems {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final int MAX = 5000, SCAN_TICKS = 10, SAVE_TICKS = 1200;

    private static final Map<String, ItemStack> SEEN = new HashMap<>();
    private static JsonObject saved = new JsonObject(); // read at start, turned into stacks only when needed
    private static Path file;
    private static boolean dirty;
    private static int ticks;

    private static Map<String, String> idByName = Map.of();
    private static long namesFor = -1;
    private static boolean namesWithItemList;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "modbyvi-item-icons");
        t.setDaemon(true);
        return t;
    });

    private SeenItems() {}

    public static void register(Path configDir) {
        file = configDir.resolve("skyhub_item_icons.json");
        if (Files.exists(file)) {
            try {
                saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("Could not read the remembered item icons, keeping a copy as .bad", e);
                try {
                    Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {}
            }
        }
        ClientTickEvents.END_CLIENT_TICK.register(SeenItems::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            save();
            WRITER.shutdown();
            try {
                WRITER.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** A copy of the remembered item, or null. */
    static ItemStack get(String id) {
        ItemStack stack = SEEN.get(id);
        if (stack == null && saved.has(id)) {
            try {
                stack = ItemStack.CODEC.parse(ops(), saved.get(id)).result().orElse(null);
            } catch (RuntimeException e) {
                stack = null;
            }
            if (stack != null) SEEN.put(id, stack);
            else saved.remove(id);
        }
        return stack == null ? null : stack.copy();
    }

    private static DynamicOps<JsonElement> ops() {
        return RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY).createSerializationContext(JsonOps.INSTANCE);
    }

    private static void tick(Minecraft mc) {
        if (++ticks % SAVE_TICKS == 0) save();
        if (mc.player == null || ticks % SCAN_TICKS != 0) return;
        try {
            for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
                remember(mc.player.getInventory().getItem(i), false);
            }
            if (mc.gui.screen() instanceof AbstractContainerScreen<?> menu) {
                String title = menu.getTitle().getString();
                // Bazaar menu items often have no SkyBlock id, so there they are matched by name
                boolean bazaar = title.contains("Bazaar") || title.contains("\u279c");
                if (bazaar) ItemPricer.tickShared(); // the product names are needed to match them
                for (Slot slot : menu.getMenu().slots) remember(slot.getItem(), bazaar);
            }
        } catch (RuntimeException e) {
            LOGGER.debug("Could not remember an item's look", e);
        }
    }

    private static void remember(ItemStack real, boolean matchByName) {
        if (real.isEmpty()) return;
        CustomData data = real.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        String id = tag.getStringOr("id", "");
        boolean byName = false;
        if (id.equals("PET") || id.endsWith("RUNE") || id.equals("ATTRIBUTE_SHARD")) return; // one id, many looks
        CompoundTag look = new CompoundTag();
        look.putString("id", id);
        if (id.equals("ENCHANTED_BOOK")) {
            CompoundTag levels = tag.getCompoundOrEmpty("enchantments");
            if (levels.keySet().size() != 1) return; // mixed books are not Bazaar products
            String enchant = levels.keySet().iterator().next();
            id = "ENCHANTMENT_" + enchant.toUpperCase(java.util.Locale.ROOT) + "_" + levels.getIntOr(enchant, 0);
            look.put("enchantments", levels.copy());
        } else if (id.isEmpty()) {
            if (!matchByName) return;
            id = names().getOrDefault(Text.name(real), "");
            if (id.isEmpty()) return;
            byName = true;
            look.putString("id", id);
        }
        ItemStack old = get(id);
        if (byName && old != null) return; // a name match is a guess: never let it replace what we have
        if (old == null && saved.size() >= MAX) return;

        ItemStack copy = new ItemStack(real.getItem());
        copy(real, copy, DataComponents.ITEM_MODEL);
        copy(real, copy, DataComponents.PROFILE);
        copy(real, copy, DataComponents.DYED_COLOR);
        copy(real, copy, DataComponents.CUSTOM_MODEL_DATA);
        if (real.hasFoil()) copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        copy.set(DataComponents.CUSTOM_DATA, CustomData.of(look));
        if (old != null && ItemStack.isSameItemSameComponents(old, copy)) return;

        JsonElement json = ItemStack.CODEC.encodeStart(ops(), copy).result().orElse(null);
        if (json == null) return;
        saved.add(id, json);
        SEEN.put(id, copy);
        dirty = true;
        BazaarItems.forget(id);
    }

    private static <T> void copy(ItemStack from, ItemStack to, DataComponentType<T> type) {
        T value = from.get(type);
        if (value != null) to.set(type, value);
    }

    /** Bazaar product name -> id, rebuilt when the product or item list changes. */
    private static Map<String, String> names() {
        BazaarPrices bz = ItemPricer.bazaar();
        boolean items = ItemPricer.items().loaded();
        if (bz.lastOk() != namesFor || items != namesWithItemList) {
            namesFor = bz.lastOk();
            namesWithItemList = items;
            Map<String, String> m = new HashMap<>();
            for (String id : bz.ids()) {
                if (!id.startsWith("ENCHANTMENT_")) m.put(BazaarItems.name(id), id);
            }
            idByName = m;
        }
        return idByName;
    }

    /** Copies on the game thread; turning it into text and writing happen in the background. */
    private static void save() {
        if (!dirty || file == null || WRITER.isShutdown()) return;
        dirty = false;
        JsonObject copy = new JsonObject(); // the entries themselves are never changed once added
        saved.entrySet().forEach(e -> copy.add(e.getKey(), e.getValue()));
        WRITER.execute(() -> {
            try {
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, new Gson().toJson(copy));
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.warn("Could not save the remembered item icons", e);
            }
        });
    }
}
