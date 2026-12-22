package vi.modid.bazaar;

import org.slf4j.LoggerFactory;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.io.IOException;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ResolvableProfile;
import vi.modid.diana.SkyBlockItems;
import vi.modid.hunting.ShardData;
import vi.modid.skyblock.ItemPricer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Display names and icons for Bazaar product ids, from Hypixel's item list with fallbacks. Game thread only. */
public final class BazaarItems {
    /** Hypixel reports old (1.8) material names; these are the ones that do not map by name alone. */
    private static final Map<String, String> LEGACY = Map.ofEntries(
            Map.entry("SKULL_ITEM", "player_head"), Map.entry("LOG", "oak_log"), Map.entry("LOG_2", "acacia_log"),
            Map.entry("SAPLING", "oak_sapling"), Map.entry("WOOL", "white_wool"), Map.entry("WOOD", "oak_planks"),
            Map.entry("STAINED_CLAY", "terracotta"), Map.entry("HARD_CLAY", "terracotta"), Map.entry("EXP_BOTTLE", "experience_bottle"),
            Map.entry("FIREWORK_CHARGE", "firework_star"), Map.entry("FIREWORK", "firework_rocket"), Map.entry("FIREBALL", "fire_charge"),
            Map.entry("SULPHUR", "gunpowder"), Map.entry("NETHER_STALK", "nether_wart"), Map.entry("WATCH", "clock"),
            Map.entry("RED_ROSE", "poppy"), Map.entry("YELLOW_FLOWER", "dandelion"), Map.entry("DOUBLE_PLANT", "sunflower"),
            Map.entry("LONG_GRASS", "short_grass"), Map.entry("LEAVES", "oak_leaves"), Map.entry("WATER_LILY", "lily_pad"),
            Map.entry("RAW_CHICKEN", "chicken"), Map.entry("RAW_BEEF", "beef"), Map.entry("PORK", "porkchop"),
            Map.entry("GRILLED_PORK", "cooked_porkchop"), Map.entry("COOKED_FISH", "cooked_cod"),
            Map.entry("MUSHROOM_SOUP", "mushroom_stew"), Map.entry("SNOW_BALL", "snowball"),
            Map.entry("SPECKLED_MELON", "glistering_melon_slice"), Map.entry("MELON", "melon_slice"),
            Map.entry("CARROT_ITEM", "carrot"), Map.entry("CARROT_STICK", "carrot_on_a_stick"), Map.entry("POTATO_ITEM", "potato"),
            Map.entry("SEEDS", "wheat_seeds"), Map.entry("NETHER_BRICK_ITEM", "nether_brick"), Map.entry("CLAY_BRICK", "brick"),
            Map.entry("BRICK", "bricks"), Map.entry("SMOOTH_BRICK", "stone_bricks"), Map.entry("STEP", "smooth_stone_slab"),
            Map.entry("ENDER_STONE", "end_stone"), Map.entry("MYCEL", "mycelium"), Map.entry("WORKBENCH", "crafting_table"),
            Map.entry("ENCHANTMENT_TABLE", "enchanting_table"), Map.entry("BREWING_STAND_ITEM", "brewing_stand"),
            Map.entry("CAULDRON_ITEM", "cauldron"), Map.entry("FLOWER_POT_ITEM", "flower_pot"), Map.entry("THIN_GLASS", "glass_pane"),
            Map.entry("IRON_FENCE", "iron_bars"), Map.entry("NETHER_FENCE", "nether_brick_fence"), Map.entry("WEB", "cobweb"),
            Map.entry("STAINED_GLASS", "white_stained_glass"), Map.entry("STAINED_GLASS_PANE", "white_stained_glass_pane"),
            Map.entry("DIODE", "repeater"), Map.entry("REDSTONE_COMPARATOR", "comparator"), Map.entry("PISTON_BASE", "piston"),
            Map.entry("EYE_OF_ENDER", "ender_eye"), Map.entry("BOAT", "oak_boat"), Map.entry("EMPTY_MAP", "map"),
            Map.entry("MONSTER_EGG", "pig_spawn_egg"), Map.entry("LEASH", "lead"), Map.entry("BOOK_AND_QUILL", "writable_book"));

    /** Old materials where the damage value picks the item. */
    private static final Map<String, String[]> VARIANTS = Map.of(
            "INK_SACK", new String[]{"ink_sac", "red_dye", "green_dye", "cocoa_beans", "lapis_lazuli", "purple_dye",
                    "cyan_dye", "light_gray_dye", "gray_dye", "pink_dye", "lime_dye", "yellow_dye", "light_blue_dye",
                    "magenta_dye", "orange_dye", "bone_meal"},
            "RAW_FISH", new String[]{"cod", "salmon", "tropical_fish", "pufferfish"},
            "LOG", new String[]{"oak_log", "spruce_log", "birch_log", "jungle_log"},
            "LOG_2", new String[]{"acacia_log", "dark_oak_log"},
            "SAND", new String[]{"sand", "red_sand"},
            "SKULL_ITEM", new String[]{"skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head"});

    /** Essences are not in Hypixel's item list, so each one gets a vanilla stand-in until a real one is seen. */
    private static final Map<String, String> ESSENCES = Map.of(
            "WITHER", "wither_skeleton_skull", "UNDEAD", "rotten_flesh", "DRAGON", "dragon_breath",
            "GOLD", "gold_nugget", "DIAMOND", "diamond", "ICE", "ice", "SPIDER", "spider_eye",
            "CRIMSON", "blaze_powder", "FOREST", "oak_sapling");

    private static final Pattern ENCHANT = Pattern.compile("^ENCHANTMENT_(.+)_(\\d{1,3})$");

    private static final Map<String, ItemStack> STACKS = new HashMap<>();
    private static boolean stacksHaveItemList;
    private static Object modelsSeen; // changes when resource packs reload

    private BazaarItems() {}

    public static String name(String id) {
        SkyBlockItems.Info info = ItemPricer.items().byId(id);
        if (info != null && !info.name().isEmpty() && !id.startsWith("ENCHANTMENT_")) {
            return info.name().replaceAll("%%\\w+%%", "").trim();
        }
        ShardData.Shard shard = id.startsWith("SHARD_") ? ShardData.get().byBazaarId(id) : null;
        return shard != null ? shard.fullName() : AlertLogic.prettyName(id);
    }

    /** Built on first use and kept. Never throws. */
    public static ItemStack icon(String id) {
        boolean loaded = ItemPricer.items().loaded();
        if (loaded != stacksHaveItemList) {
            stacksHaveItemList = loaded;
            STACKS.clear(); // rebuild the stand-ins now that materials and skins are known
        }
        Object models = Minecraft.getInstance().getModelManager().getItemModel(Identifier.withDefaultNamespace("stone"));
        if (models != modelsSeen) {
            modelsSeen = models;
            STACKS.clear(); // a pack was added or removed (Hypixel's loads on join)
        }
        ItemStack cached = STACKS.get(id);
        if (cached != null) return cached;
        try {
            ItemStack stack = build(id);
            STACKS.put(id, stack);
            return stack;
        } catch (RuntimeException e) {
            return ItemStack.EMPTY; // not cached, so it is tried again
        }
    }

    /** Drop one cached icon, because a real copy of the item has just been seen. */
    static void forget(String id) { STACKS.remove(id); }

    private static Map<String, String> shardHeads;

    /** The head each shard shows in game, from the NotEnoughUpdates item data. */
    private static String shardHead(String id) {
        if (shardHeads == null) {
            shardHeads = new HashMap<>();
            try (InputStream in = BazaarItems.class.getResourceAsStream("/assets/modbyvi/hunting/shard_heads.json")) {
                if (in != null) {
                    for (var e : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                            .getAsJsonObject().entrySet()) shardHeads.put(e.getKey(), e.getValue().getAsString());
                }
            } catch (IOException | RuntimeException e) {
                LoggerFactory.getLogger("skyhub").warn("Could not read the shard heads", e);
            }
        }
        return shardHeads.get(id);
    }

    private static ItemStack head(String id, String skin) {
        ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
        Multimap<String, Property> props = LinkedHashMultimap.create();
        props.put("textures", new Property("textures", skin));
        UUID uuid = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
        stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "", new PropertyMap(props))));
        return stack;
    }

    private static ItemStack build(String id) {
        String shardSkin = shardHead(id);
        if (shardSkin != null) return head(id, shardSkin);
        // a real copy the player has seen carries exactly what texture packs look at
        ItemStack seen = SeenItems.get(id);
        if (seen != null) {
            Identifier model = seen.get(DataComponents.ITEM_MODEL);
            if (model != null && hasModel(model)) {
                seen.set(DataComponents.CUSTOM_NAME, Component.literal(name(id)));
                return seen;
            }
        }
        SkyBlockItems.Info info = ItemPricer.items().byId(id);
        ItemStack stack;
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        Matcher enchant = ENCHANT.matcher(id);
        if (enchant.matches()) {
            stack = new ItemStack(Items.ENCHANTED_BOOK);
            tag.putString("id", "ENCHANTED_BOOK");
            CompoundTag levels = new CompoundTag();
            levels.putInt(enchant.group(1).toLowerCase(Locale.ROOT), Integer.parseInt(enchant.group(2)));
            tag.put("enchantments", levels);
        } else if (info == null) {
            stack = new ItemStack(fallback(id));
        } else {
            stack = new ItemStack(item(info.material(), info.durability()));
            if (stack.getItem() == Items.PLAYER_HEAD && info.skin() != null) {
                Multimap<String, Property> props = LinkedHashMultimap.create();
                props.put("textures", new Property("textures", info.skin()));
                UUID uuid = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
                stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "", new PropertyMap(props))));
            }
            if (info.color() >= 0) stack.set(DataComponents.DYED_COLOR, new DyedItemColor(info.color()));
            if (info.glowing() || id.startsWith("ENCHANTED_")) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            // Hypixel's own pack (and packs over it) pick the texture by this; skip it while the model is not loaded
            Identifier model = info.itemModel().isEmpty() ? null : Identifier.tryParse(info.itemModel());
            if (model != null && hasModel(model)) stack.set(DataComponents.ITEM_MODEL, model);
            else if (stack.getItem() == Items.PAPER) stack = retype(stack, paperStandIn(id));
        }
        // other packs (and mods such as Firmament) pick by the SkyBlock id or the name
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name(id)));
        return stack;
    }

    private static boolean hasModel(Identifier model) {
        ModelManager models = Minecraft.getInstance().getModelManager();
        // unknown ids all return the same "missing" model
        return models.getItemModel(model) != models.getItemModel(Identifier.fromNamespaceAndPath("modbyvi", "no_such_model"));
    }

    private static ItemStack retype(ItemStack from, Item to) {
        if (to == Items.PAPER) return from;
        ItemStack stack = new ItemStack(to);
        if (from.has(DataComponents.ENCHANTMENT_GLINT_OVERRIDE)) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    private static Item paperStandIn(String id) {
        if (id.endsWith("_GEM")) return Items.AMETHYST_SHARD;
        if (id.endsWith("_CRYSTAL")) return Items.AMETHYST_CLUSTER;
        return Items.PAPER;
    }

    private static Item fallback(String id) {
        if (id.startsWith("SHARD_")) return Items.PRISMARINE_SHARD;
        if (id.startsWith("ESSENCE_")) {
            Identifier key = Identifier.tryParse("minecraft:" + ESSENCES.getOrDefault(id.substring(8), "nether_star"));
            return key == null ? Items.NETHER_STAR : BuiltInRegistries.ITEM.getValue(key);
        }
        int colon = id.indexOf(':');
        String material = colon < 0 ? id : id.substring(0, colon);
        int data = 0;
        if (colon >= 0) {
            try { data = Integer.parseInt(id.substring(colon + 1)); } catch (NumberFormatException ignored) {}
        }
        return item(material, data);
    }

    private static Item item(String material, int durability) {
        if (material == null || material.isEmpty()) return Items.PAPER;
        String m = material.toUpperCase(Locale.ROOT);
        String[] variants = VARIANTS.get(m);
        String path = variants != null && durability >= 0 && durability < variants.length ? variants[durability]
                : LEGACY.getOrDefault(m, m.toLowerCase(Locale.ROOT)
                        .replaceFirst("^gold_(?!ingot|nugget|ore|block)", "golden_").replaceFirst("^wood_", "wooden_")
                        .replaceFirst("_spade$", "_shovel"));
        Identifier key = Identifier.tryParse("minecraft:" + path);
        if (key == null) return Items.PAPER;
        Item it = BuiltInRegistries.ITEM.getValue(key);
        return it == null || it == Items.AIR ? Items.PAPER : it;
    }
}
