package vi.modid.client;

import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import vi.modid.diana.SkyBlockItems;
import vi.modid.fishing.FishingChat;
import vi.modid.foraging.ForagingChat;
import vi.modid.misc.RareDropAnimationFeature;
import vi.modid.misc.RareDropChat;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Rare drop -> Totem of Undying style pop-up with the dropped item.
 * The item to show: the real one from your inventory if it lands there within ~1.5s (so heads, dyes and enchant
 * glint look right), otherwise one built from Hypixel's item list (head texture included), otherwise a stand-in.
 */
public final class RareDropAnimationClient {
    private static final long WAIT_FOR_ITEM_MS = 1_500;
    private static final int ANIMATION_TICKS = 45; // vanilla pop-up lasts 40 ticks
    private static final int MAX_QUEUE = 5;

    private record Pending(String name, boolean book, boolean pet, long deadline) {}

    private static RareDropAnimationFeature feature;
    private static final Deque<Pending> QUEUE = new ArrayDeque<>();
    private static final ForagingChat GIFT_CHAT = new ForagingChat();
    private static int cooldown;

    private RareDropAnimationClient() {}

    public static void register(RareDropAnimationFeature f) {
        feature = f;
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            String plain = Text.strip(message.getString());
            // keep the tree-gift reader in step even when the feature is off
            List<ForagingChat.Event> gift = GIFT_CHAT.feed(plain, null, System.currentTimeMillis());
            if (!feature.isEnabled()) return;
            onChat(plain, gift);
        });
        ClientTickEvents.END_CLIENT_TICK.register(RareDropAnimationClient::tick);
    }

    private static void onChat(String plain, List<ForagingChat.Event> gift) {
        long deadline = System.currentTimeMillis() + WAIT_FOR_ITEM_MS;
        RareDropChat.Drop d = RareDropChat.parse(plain);
        if (d != null) {
            boolean ok = d.pet() ? feature.pets.get() : d.level() >= feature.minLevel() && rarityOk(d.book() ? null : d.item());
            debug("drop '" + plain + "' -> " + d + (ok ? " (play)" : " (filtered)"));
            if (ok) queue(new Pending(d.item(), d.book(), d.pet(), deadline));
            return;
        }
        FishingChat.Event e = FishingChat.parse(plain);
        if (e != null && e.kind() == FishingChat.Kind.TREASURE) {
            int want = switch (feature.treasure.get()) { case "All" -> 1; case "GREAT and up" -> 2; case "OUTSTANDING only" -> 3; default -> 99; };
            int got = switch (e.tier()) { case "OUTSTANDING" -> 3; case "GREAT" -> 2; default -> 1; };
            debug("treasure '" + plain + "' " + (got >= want ? "(play)" : "(filtered)"));
            if (got >= want) queue(new Pending(e.name(), e.name().startsWith("Enchanted Book"), false, deadline));
            return;
        }
        if (e != null && e.kind() == FishingChat.Kind.TROPHY) {
            int want = switch (feature.trophies.get()) { case "All" -> 1; case "GOLD and up" -> 3; case "DIAMOND only" -> 4; default -> 99; };
            int got = switch (e.tier()) { case "DIAMOND" -> 4; case "GOLD" -> 3; case "SILVER" -> 2; default -> 1; };
            debug("trophy '" + plain + "' " + (got >= want ? "(play)" : "(filtered)"));
            if (got >= want) queue(new Pending(e.name(), false, false, deadline));
            return;
        }
        if (feature.treeGift.get()) {
            for (ForagingChat.Event g : gift) {
                if (g.kind() != ForagingChat.Kind.BONUS) continue;
                String item = g.name();
                boolean book = item.startsWith("Enchanted Book");
                if (book) item = item.replaceFirst("(?i)^Enchanted Book\\s*\\((.+)\\)$", "$1");
                debug("tree gift bonus '" + plain + "' (play)");
                queue(new Pending(item, book, false, deadline));
            }
        }
    }

    /** Unknown items (not in Hypixel's list, e.g. books) always pass: we can't tell their rarity. */
    private static boolean rarityOk(String item) {
        int min = feature.minRarityRank();
        if (min < 0 || item == null) return true;
        SkyBlockItems.Info info = ItemPricer.items().find(item);
        if (info == null) return true;
        return Text.rarityRank(info.tier()) >= min;
    }

    private static void queue(Pending p) {
        if (QUEUE.size() < MAX_QUEUE) QUEUE.add(p);
    }

    private static void debug(String s) { if (feature.debug.get()) SkyHubClient.LOGGER.info("[rare drop] {}", s); }

    // ------------------------------------------------------------------ playing

    private static void tick(Minecraft mc) {
        if (cooldown > 0) cooldown--;
        if (mc.player == null) { QUEUE.clear(); return; }
        if (feature.isEnabled()) ItemPricer.items().tick(); // item list for building stand-in items
        if (cooldown > 0 || QUEUE.isEmpty()) return;
        Pending p = QUEUE.peekFirst();
        ItemStack found = findInInventory(mc.player.getInventory(), p);
        if (found == null && System.currentTimeMillis() < p.deadline()) return; // give it a moment to arrive
        QUEUE.pollFirst();
        play(mc, found != null ? found.copyWithCount(1) : build(p));
    }

    private static void play(Minecraft mc, ItemStack stack) {
        mc.gameRenderer.displayItemActivation(stack);
        if (feature.sound.get()) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.TOTEM_USE, 1.0f, (float) (double) feature.volume.get()));
        }
        cooldown = ANIMATION_TICKS;
    }

    /** The "Test" button: plays the animation with whatever you're holding (a diamond if nothing). */
    public static void test() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        ItemStack held = mc.player.getMainHandItem();
        // close the menu so you can see it
        mc.setScreenAndShow(null);
        play(mc, held.isEmpty() ? new ItemStack(Items.DIAMOND) : held.copyWithCount(1));
    }

    private static ItemStack findInInventory(Inventory inv, Pending p) {
        String want = Text.norm(p.name());
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            String name = Text.norm(Text.name(s));
            if (p.book()) {
                if (!name.equals("enchanted book")) continue;
                for (String l : Text.lore(s)) if (Text.norm(l).startsWith(want)) return s;
                continue;
            }
            if (name.equals(want)) return s;
            if (p.pet() && name.endsWith(want)) return s; // "[Lvl 1] Ender Dragon"
            if (name.startsWith(want + " ") && name.matches(".* (bronze|silver|gold|diamond)$")) return s; // trophy fish
        }
        return null;
    }

    // ------------------------------------------------------------------ building a stand-in item

    /** Hypixel still reports old (1.8) material names; the ones that don't map by name alone. */
    private static final Map<String, String> LEGACY = Map.ofEntries(
            Map.entry("SKULL_ITEM", "player_head"), Map.entry("INK_SACK", "ink_sac"), Map.entry("RAW_FISH", "cod"),
            Map.entry("LOG", "oak_log"), Map.entry("LOG_2", "acacia_log"), Map.entry("SAPLING", "oak_sapling"),
            Map.entry("WOOL", "white_wool"), Map.entry("STAINED_CLAY", "terracotta"), Map.entry("EXP_BOTTLE", "experience_bottle"),
            Map.entry("FIREWORK_CHARGE", "firework_star"), Map.entry("SULPHUR", "gunpowder"), Map.entry("NETHER_STALK", "nether_wart"),
            Map.entry("WATCH", "clock"), Map.entry("RED_ROSE", "poppy"), Map.entry("YELLOW_FLOWER", "dandelion"),
            Map.entry("RAW_CHICKEN", "chicken"), Map.entry("RAW_BEEF", "beef"), Map.entry("PORK", "porkchop"),
            Map.entry("SNOW_BALL", "snowball"), Map.entry("WOOD_SWORD", "wooden_sword"), Map.entry("GOLD_SWORD", "golden_sword"),
            Map.entry("SPECKLED_MELON", "glistering_melon_slice"), Map.entry("MELON", "melon_slice"), Map.entry("CARROT_ITEM", "carrot"),
            Map.entry("POTATO_ITEM", "potato"), Map.entry("SEEDS", "wheat_seeds"), Map.entry("NETHER_BRICK_ITEM", "nether_brick"),
            Map.entry("QUARTZ", "quartz"), Map.entry("RECORD_3", "music_disc_blocks"), Map.entry("GOLD_RECORD", "music_disc_13"),
            Map.entry("GREEN_RECORD", "music_disc_cat"), Map.entry("WEB", "cobweb"), Map.entry("STAINED_GLASS", "white_stained_glass"),
            Map.entry("STAINED_GLASS_PANE", "white_stained_glass_pane"), Map.entry("SKULL", "skeleton_skull"),
            Map.entry("MONSTER_EGG", "pig_spawn_egg"), Map.entry("LEASH", "lead"), Map.entry("BOOK_AND_QUILL", "writable_book"));

    private static ItemStack build(Pending p) {
        ItemStack stack;
        SkyBlockItems.Info info = p.book() ? null : ItemPricer.items().find(p.name());
        if (p.book()) {
            stack = new ItemStack(Items.ENCHANTED_BOOK);
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        } else if (info != null) {
            stack = new ItemStack(item(info.material()));
            if (stack.getItem() == Items.PLAYER_HEAD && info.skin() != null) {
                Multimap<String, Property> props = LinkedHashMultimap.create();
                props.put("textures", new Property("textures", info.skin()));
                UUID id = UUID.nameUUIDFromBytes(info.id().getBytes(StandardCharsets.UTF_8));
                stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(id, "", new PropertyMap(props))));
            }
            if (info.id().startsWith("ENCHANTED_") || info.id().contains("_STAR")) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        } else {
            stack = new ItemStack(p.pet() ? Items.BONE : Items.NETHER_STAR);
        }
        String tier = p.book() ? "MYTHIC" : info != null ? info.tier() : "COMMON";
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(p.book() ? "Enchanted Book (" + p.name() + ")" : p.name())
                .withColor(Text.rarityColor(tier) & 0xFFFFFF));
        return stack;
    }

    private static Item item(String material) {
        if (material == null || material.isEmpty()) return Items.NETHER_STAR;
        String m = material.toUpperCase(Locale.ROOT);
        String id = LEGACY.getOrDefault(m, m.toLowerCase(Locale.ROOT)
                .replaceFirst("^gold_", "golden_").replaceFirst("^wood_", "wooden_"));
        Item it = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
        return it == null || it == Items.AIR ? Items.NETHER_STAR : it;
    }
}
