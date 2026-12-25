package vi.modid.pets;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads pet names out of the Pets menu and chat. No game classes, so it can be checked on its own. */
public final class PetText {
    /** "[Lvl 100] Scatha", with an optional favourite star, level tag or skin mark. */
    private static final Pattern ITEM = Pattern.compile(
            "^(\u2b50 )?\\[Lvl (\\d{1,3})\\] (?:\\[[^\\]]{1,12}\\] )?(.+?)(?: \u2726)?$");
    private static final Pattern MENU = Pattern.compile("^(?:\\(\\d+/\\d+\\) )?Pets(?: \\(\\d+/\\d+\\))?(?:: \".*\")?$");
    private static final Pattern ON = Pattern.compile(
            "^(?:You summoned your |Autopet equipped your \\[Lvl \\d{1,3}\\] )(?:\\[[^\\]]{1,12}\\] )?(.+?)(?: \u2726)?[!.].*");
    private static final Pattern OFF = Pattern.compile("^You despawned your .+");

    public record Name(String name, int level, boolean favourite) {}

    private PetText() {}

    public static boolean isPetsMenu(String title) { return MENU.matcher(title).matches(); }

    public static Name item(String itemName) {
        Matcher m = ITEM.matcher(itemName.trim());
        return m.matches() ? new Name(m.group(3).trim(), Integer.parseInt(m.group(2)), m.group(1) != null) : null;
    }

    /** Only real pet items say how to summon or despawn them; autopet rules and the like do not. */
    public static boolean isOwnedPet(List<String> lore) {
        return lore.stream().anyMatch(l -> l.contains("to summon") || l.contains("to despawn"));
    }

    public static boolean isEquipped(List<String> lore) {
        return lore.stream().anyMatch(l -> l.contains("to despawn"));
    }

    private static final Pattern PAGE = Pattern.compile("\\((\\d+)/\\d+\\)");

    /** Which page a Pets menu title says it is, 1 when it does not say. */
    public static int page(String title) {
        Matcher m = PAGE.matcher(title);
        return m.find() && m.group(1).length() < 4 ? Integer.parseInt(m.group(1)) : 1;
    }

    /** True only for a pet whose click would summon it. */
    public static boolean canSummon(List<String> lore) {
        return lore.stream().anyMatch(l -> l.contains("to summon")) && !isEquipped(lore);
    }

    private static final Pattern SKILL = Pattern.compile("^([A-Z][a-z]+) (?:Pet|Mount|Morph)\\b.*");

    /** The skill a pet levels, from the "Mining Pet" line in its lore, or "" if it has none. */
    public static String skill(List<String> lore) {
        for (String line : lore) {
            Matcher m = SKILL.matcher(line.trim());
            if (m.matches()) return m.group(1);
        }
        return "";
    }

    /** The pet a chat line says you now have out, "" when it says you put yours away, else null. */
    public static String chat(String line) {
        Matcher m = ON.matcher(line);
        if (m.matches()) return m.group(1).trim();
        return OFF.matcher(line).matches() ? "" : null;
    }
}
