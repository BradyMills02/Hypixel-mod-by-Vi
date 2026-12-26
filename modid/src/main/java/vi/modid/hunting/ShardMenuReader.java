package vi.modid.hunting;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads your shard counts out of the Hunting Box (/huntingbox) and the Attribute Menu (/am) whenever one is open.
 *
 * Hypixel's exact tooltip wording isn't documented, so the patterns are loose. If counts come out wrong,
 * turn on the debug setting and the full tooltip of every shard in those menus is written to latest.log.
 */
public final class ShardMenuReader {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");

    private static final Pattern LEVEL_SUFFIX = Pattern.compile("^(.*?)\\s+([IVX]{1,4}|\\d{1,2})$");
    private static final Pattern LEVEL = Pattern.compile("(?i)\\blevel:?\\s*(\\d{1,2}|[IVX]{1,4})\\b");
    private static final Pattern FRACTION = Pattern.compile("([\\d,]+)\\s*/\\s*([\\d,]+)");
    // "Syphon 3 shards to level up!", "Syphon 1 shard to unlock!", "Syphon 3 more ..." (never the "to max" number)
    private static final Pattern SYPHON_NEXT = Pattern.compile(
            "(?i)syphon\\s+([\\d,]+)\\s+(?:more\\b(?!\\s+to\\s+max)|shards?\\s+to\\s+(?:level\\s+up|(unlock)))");
    private static final Pattern OWNED = Pattern.compile(
            "(?i)(?:owned|amount|you have|in (?:your )?hunting box|stored|available)\\s*:?\\s*x?([\\d,]+)");

    private static BooleanSupplier debug = () -> false;
    private static String lastTitle = "";
    private static final Set<String> logged = new HashSet<>();
    private static int ticks;

    private ShardMenuReader() {}

    public static void setDebug(BooleanSupplier d) { debug = d; }

    /** True when the open screen is the Hunting Box or Attribute Menu. */
    public static boolean isShardMenu(String title) {
        String t = title.toLowerCase(Locale.ROOT);
        return t.contains("hunting box") || t.contains("attribute");
    }

    /** Call every client tick. */
    public static void tick(Minecraft mc) {
        Screen screen = mc.gui.screen();
        if (!(screen instanceof AbstractContainerScreen<?> cs)) {
            if (!lastTitle.isEmpty()) ShardOwnership.saveIfDirty();
            lastTitle = "";
            return;
        }
        String title = strip(cs.getTitle().getString());
        if (!title.equals(lastTitle)) {
            lastTitle = title;
            logged.clear();
        }
        if (!isShardMenu(title) || ++ticks % 5 != 0) return;
        ShardData data = ShardData.get();
        if (!data.loaded()) return;

        for (Slot slot : cs.getMenu().slots) {
            if (slot.container instanceof Inventory) continue; // your own inventory
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            String name = strip(stack.getHoverName().getString());
            ShardData.Shard shard = identify(data, name);
            if (shard == null) {
                // Hunting Box items may be named without the word "Shard": log them so their names can be seen
                if (debug.getAsBoolean() && !name.isEmpty() && logged.add(name)) {
                    LOGGER.info("[shard menu] not recognised: '{}' slot {} '{}'\n  {}", title, slot.index, name,
                            String.join("\n  ", lore(stack)));
                }
                continue;
            }
            List<String> lore = lore(stack);
            if (debug.getAsBoolean() && logged.add(name)) {
                LOGGER.info("[shard menu] '{}' slot {} '{}' x{} -> {}\n  {}", title, slot.index, name, stack.getCount(),
                        shard.id, String.join("\n  ", lore));
            }
            read(shard, name, lore);
        }
    }

    /** Which shard an item in these menus is: by attribute name ("Hitman Cooldown V") or shard name ("Rabbit Mafioso Shard"). */
    public static ShardData.Shard identify(ShardData data, String name) {
        String base = name;
        Matcher m = LEVEL_SUFFIX.matcher(name);
        if (m.matches()) base = m.group(1);
        ShardData.Shard s = data.byAbility(base);
        if (s == null) s = data.byAbility(name);
        if (s == null && name.contains("Shard")) s = data.byName(base);
        if (s == null) s = data.findInText(name);
        return s;
    }

    private static void read(ShardData.Shard shard, String name, List<String> lore) {
        ShardRarity rarity = shard.rarity;
        boolean maxed = false;
        Integer level = null, progress = null, box = null, overall = null;

        Matcher m = LEVEL_SUFFIX.matcher(name);
        if (m.matches()) level = parseLevel(m.group(2));

        for (String l : lore) {
            String low = l.toLowerCase(Locale.ROOT);
            if (low.contains("maxed") || low.contains("max level")) maxed = true;
            if (level == null && (m = LEVEL.matcher(l)).find()) level = parseLevel(m.group(1));
            if ((m = SYPHON_NEXT.matcher(l)).find() && (level != null || m.group(2) != null)) {
                if (level == null) level = 0; // not unlocked yet, so no level is written anywhere
                progress = rarity.shardsForNext(level) - num(m.group(1));
            } else if ((low.contains("progress") || low.contains("syphon") || low.contains("level"))
                    && (m = FRACTION.matcher(l)).find()) {
                int a = num(m.group(1)), b = num(m.group(2));
                if (b == rarity.maxShards()) overall = a;   // e.g. "40/96"
                else progress = a;                          // progress toward the next level
            }
            if (box == null && (m = OWNED.matcher(l)).find()) box = num(m.group(1));
        }

        Integer syphoned = null;
        if (maxed) syphoned = rarity.maxShards();
        else if (overall != null) syphoned = overall;
        else if (level != null) {
            int floor = rarity.shardsForLevel(level);
            syphoned = floor + (progress == null ? 0 : Math.max(0, progress));
            // only the level was shown: keep a more exact count we already have for that same level
            if (progress == null && ShardOwnership.known(shard.id)) {
                int old = ShardOwnership.get(shard.id).syphoned;
                if (old >= floor && old < floor + rarity.shardsForNext(level)) syphoned = old;
            }
        }
        if (syphoned == null && box == null) return;
        ShardOwnership.set(shard.id, syphoned, box);
    }

    // ------------------------------------------------------------------ helpers

    public static List<String> lore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        List<String> out = new ArrayList<>();
        if (lore != null) for (Component c : lore.lines()) out.add(strip(c.getString()));
        return out;
    }

    public static String strip(String s) {
        String r = ChatFormatting.stripFormatting(s);
        return r == null ? "" : r.trim();
    }

    public static int num(String s) {
        try {
            return Integer.parseInt(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static Integer parseLevel(String s) {
        if (s.chars().allMatch(Character::isDigit)) {
            int v = Integer.parseInt(s);
            return v >= 0 && v <= 10 ? v : null;
        }
        int total = 0, prev = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            int v = switch (s.charAt(i)) { case 'I' -> 1; case 'V' -> 5; case 'X' -> 10; default -> 0; };
            total += v < prev ? -v : v;
            prev = Math.max(prev, v);
        }
        return total >= 1 && total <= 10 ? total : null;
    }
}
