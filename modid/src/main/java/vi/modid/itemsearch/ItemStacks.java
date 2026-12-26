package vi.modid.itemsearch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;
import vi.modid.bazaar.BazaarItems;
import vi.modid.skyblock.ItemPricer;
import vi.modid.skyblock.Text;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Turns game item stacks into remembered items and back into icons. */
public final class ItemStacks {
    private ItemStacks() {}

    /** The stack as a remembered item, or null for empty slots and the SkyBlock menu star. */
    public static ItemIndex.Item read(ItemStack stack, long count) {
        if (stack.isEmpty()) return null;
        String name = MenuNames.clean(stack.getHoverName().getString());
        String id = Text.skyblockId(stack);
        if (name.isEmpty() || id.equals("SKYBLOCK_MENU")) return null;
        String key = key(stack, id, name);
        String skin = skin(stack);
        if (key.startsWith("PET_")) {
            name = name.replaceFirst("^\\[Lvl \\d+\\]\\s*", "");
        } else {
            // reforges and stars change the shown name, so use the item's own name where it is known
            String known = knownName(key);
            if (known != null) name = known;
        }
        ItemIndex.Item item = new ItemIndex.Item(key, name,
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), skin, count);
        item.styled = legacy(stack.getHoverName());
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null && !lore.lines().isEmpty()) item.lore = lore.lines().stream().map(ItemStacks::legacy).toList();
        return item;
    }

    /** Text with its colours written back as § codes, so it can be saved and shown again. */
    private static String legacy(Component text) {
        StringBuilder out = new StringBuilder();
        text.visit((style, part) -> {
            if (part.isEmpty()) return Optional.empty();
            out.append("§r");
            if (style.getColor() != null) {
                for (ChatFormatting f : ChatFormatting.values()) {
                    TextColor c = TextColor.fromLegacyFormat(f);
                    if (c != null && c.getValue() == style.getColor().getValue()) {
                        out.append(f); // toString is the § code
                        break;
                    }
                }
            }
            if (style.isBold()) out.append("§l");
            if (style.isStrikethrough()) out.append("§m");
            if (style.isUnderlined()) out.append("§n");
            if (style.isObfuscated()) out.append("§k");
            out.append(part);
            return Optional.empty();
        }, Style.EMPTY);
        return out.toString();
    }

    private static String knownName(String key) {
        if (key.startsWith("ENCHANTMENT_")) return BazaarItems.name(key);
        var info = ItemPricer.items().byId(key);
        return info == null || info.name().isEmpty() ? null : info.name().replaceAll("%%\\w+%%", "").trim();
    }

    private static String key(ItemStack stack, String id, String name) {
        if (id.isEmpty()) {
            var info = ItemPricer.items().find(name);
            return info != null ? info.id() : ItemIndex.NAME_PREFIX + Text.norm(name);
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        if (id.equals("PET")) {
            try {
                JsonObject o = JsonParser.parseString(tag.getStringOr("petInfo", "")).getAsJsonObject();
                return "PET_" + o.get("type").getAsString() + "_" + o.get("tier").getAsString();
            } catch (RuntimeException e) {
                return "PET_" + Text.norm(name.replaceFirst("^\\[Lvl \\d+\\]\\s*", ""));
            }
        }
        if (id.equals("ENCHANTED_BOOK")) { // a book with one enchant is the Bazaar product
            CompoundTag enchants = tag.getCompoundOrEmpty("enchantments");
            if (enchants.size() == 1) {
                String e = enchants.keySet().iterator().next();
                return "ENCHANTMENT_" + e.toUpperCase(Locale.ROOT) + "_" + enchants.getIntOr(e, 1);
            }
        }
        // runes, potions and the like share one id, so tell them apart by name
        if (id.equals("RUNE") || id.equals("UNIQUE_RUNE") || id.equals("POTION") || id.equals("ENCHANTED_BOOK")) {
            return ItemIndex.NAME_PREFIX + Text.norm(name);
        }
        return id;
    }

    /** SkyBlock id for a name key, once the item list knows the name. */
    public static String idByName(String name) {
        var info = ItemPricer.items().find(name);
        return info != null ? info.id() : null;
    }

    private static String skin(ItemStack stack) {
        ResolvableProfile profile = stack.get(DataComponents.PROFILE);
        if (profile == null) return null;
        for (Property p : profile.partialProfile().properties().get("textures")) return p.value();
        return null;
    }

    /** An icon for a remembered or listed item. iconId and skin may be null. */
    public static ItemStack icon(String key, String iconId, String skin) {
        if (skin != null) {
            ItemStack head = new ItemStack(Items.PLAYER_HEAD);
            Multimap<String, Property> props = LinkedHashMultimap.create();
            props.put("textures", new Property("textures", skin));
            UUID uuid = UUID.nameUUIDFromBytes(skin.getBytes(StandardCharsets.UTF_8));
            head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "", new PropertyMap(props))));
            return head;
        }
        if (ItemPricer.items().byId(key) != null || key.startsWith("ENCHANTMENT_") || iconId == null) {
            return BazaarItems.icon(key);
        }
        Identifier id = Identifier.tryParse(iconId);
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(id));
    }
}
