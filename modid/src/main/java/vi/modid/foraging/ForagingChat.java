package vi.modid.foraging;

import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Tree Gift chat block you get after helping cut a big tree (Galatea / Torrhus Canyon):
 * <pre>
 *  ▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬
 *    TREE GIFT
 *    You helped cut 34.5% of the Fig Tree.
 *    +12 rewards gained! (hover)        (hover: "Forest Whispers x40", "HOTF Experience x10", ...)
 *    BONUS GIFT
 *    Enchanted Book (First Impression I) (0.5%)
 *    A Phanpyre fell from the Tree!
 *  ▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬
 * </pre>
 * Plain text in, events out. Stateful (it remembers whether it's inside a gift block). No Minecraft code.
 */
public final class ForagingChat {
    public enum Kind { TREE, WHISPERS, HOTF_XP, FORAGING_XP, BONUS, MOB }

    /** TREE: name = tree type, value = % you cut. BONUS: name = item. MOB: name = mob. Others: value = amount. */
    public record Event(Kind kind, String name, double value) {}

    private static final Pattern SEPARATOR = Pattern.compile("^▬{20,}$");
    private static final Pattern HELPED = Pattern.compile("^You helped cut ([\\d.]+)% of the (.+?) Tree\\.?$");
    private static final Pattern REWARDS = Pattern.compile("^\\+([\\d,]+) rewards? gained!.*");
    private static final Pattern BONUS_HEADER = Pattern.compile("^BONUS GIFT$");
    private static final Pattern BONUS_ITEM = Pattern.compile("^(.+?) \\(([\\d.]+)%\\)$");
    private static final Pattern MOB = Pattern.compile("^An? (.+?) fell from the Tree!?$");
    private static final Pattern HOVER_LINE = Pattern.compile("^(.+?)\\s+x?([\\d,]+)$");

    private boolean inGift, inBonus;
    private long openedAt;

    public List<Event> feed(String rawLine, String hover, long now) {
        List<Event> out = new ArrayList<>();
        String line = Text.strip(rawLine);
        if (inGift && now - openedAt > 5_000) { inGift = false; inBonus = false; } // never saw the closing line
        if (SEPARATOR.matcher(line).matches()) {
            inGift = !inGift;
            inBonus = false;
            openedAt = now;
            return out;
        }
        Matcher m = HELPED.matcher(line);
        if (m.matches()) {
            // also works if the separator line was missed
            inGift = true;
            openedAt = now;
            out.add(new Event(Kind.TREE, Text.titleCase(m.group(2)), Double.parseDouble(m.group(1))));
            return out;
        }
        if (!inGift) return out;

        if (REWARDS.matcher(line).matches() && hover != null) {
            for (String h : hover.split("\\R")) {
                Matcher hm = HOVER_LINE.matcher(Text.strip(h));
                if (!hm.matches()) continue;
                String name = hm.group(1).trim();
                long n = Text.amount(hm.group(2));
                String low = name.toLowerCase(Locale.ROOT);
                if (low.endsWith("whispers")) out.add(new Event(Kind.WHISPERS, name, n));
                else if (low.startsWith("hotf") || low.contains("heart of the forest")) out.add(new Event(Kind.HOTF_XP, name, n));
                else if (low.contains("foraging experience") || low.contains("foraging xp")) out.add(new Event(Kind.FORAGING_XP, name, n));
            }
            return out;
        }
        if (BONUS_HEADER.matcher(line).matches()) { inBonus = true; return out; }
        m = MOB.matcher(line);
        if (m.matches()) { out.add(new Event(Kind.MOB, m.group(1).trim(), 1)); return out; }
        if (inBonus) {
            m = BONUS_ITEM.matcher(line);
            if (m.matches()) out.add(new Event(Kind.BONUS, m.group(1).trim(), Double.parseDouble(m.group(2))));
        }
        return out;
    }

    /** True while inside a Tree Gift block (its lines belong to foraging). */
    public boolean inGift() { return inGift; }
}
