package vi.modid.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the deployables are and when to warn about one. No game classes, so it can be checked on its own.
 * Durations and ranges are from the community wiki (hypixelskyblock.minecraft.wiki, "Deployables"); armour stand
 * texts and the flare head textures are the ones SkyHanni reads. Power orbs, lanterns, umberella and black holes
 * show "Name 59s" over the deployable; a totem shows "Totem of Corruption", "Remaining: 4m 3s" and "Owner: name";
 * a flare has no text and is known by its head texture.
 */
public final class Deployables {
    public enum Type { ORB, FLARE, LANTERN, UMBERELLA, BLACK_HOLE, TOTEM }

    /**
     * @param name    shown in the panel, and the text on the armour stand where there is one
     * @param item    part of the item's name that places it
     * @param range   blocks you can be away and still get the buff
     * @param seconds how long it lasts (only used where the game shows no time: flares)
     * @param skin    end of the flare's head texture address, else ""
     */
    public record Kind(String name, String item, Type type, int range, int seconds, String skin) {
        /** Glacite Lantern and Will-o'-wisp cover a whole mineshaft. */
        public boolean coversMineshaft() { return name.equals("Glacite Lantern") || name.equals("Will-o'-wisp"); }
    }

    private static Kind k(String name, String item, Type type, int range, int seconds) {
        return new Kind(name, item, type, range, seconds, "");
    }

    private static Kind flare(String name, String skin) { return new Kind(name, name, Type.FLARE, 40, 180, skin); }

    public static final Kind TOTEM = k("Totem of Corruption", "Totem of Corruption", Type.TOTEM, 30, 300);

    public static final List<Kind> KINDS = List.of(
            k("Radiant", "Radiant Power Orb", Type.ORB, 18, 30),
            k("Mana Flux", "Mana Flux Power Orb", Type.ORB, 18, 30),
            k("Overflux", "Overflux Power Orb", Type.ORB, 18, 60),
            k("Plasmaflux", "Plasmaflux Power Orb", Type.ORB, 20, 60),
            flare("Warning Flare", "22e2bf6c1ec330247927ba63479e5872ac66b06903c86c82b52dac9f1c971458"),
            flare("Alert Flare", "9d2bf9864720d87fd06b84efa80b795c48ed539b16523c3b1f1990b40c003f6b"),
            flare("SOS Flare", "c0062cc98ebda72a6a4b89783adcef2815b483a01d73ea87b3df76072a89d13b"),
            // the wiki calls the first lantern Dwarven, its item id and older texts say Golemheart
            k("Dwarven Lantern", "Dwarven Lantern", Type.LANTERN, 30, 300),
            k("Golemheart Lantern", "Golemheart Lantern", Type.LANTERN, 30, 300),
            k("Mithril Lantern", "Mithril Lantern", Type.LANTERN, 30, 300),
            k("Titanium Lantern", "Titanium Lantern", Type.LANTERN, 30, 300),
            k("Glacite Lantern", "Glacite Lantern", Type.LANTERN, 30, 300),
            k("Will-o'-wisp", "Will-o'-wisp", Type.LANTERN, 30, 300),
            k("Umberella", "Umberella", Type.UMBERELLA, 30, 300),
            k("Black Hole", "Pocket Black Hole", Type.BLACK_HOLE, 20, 180),
            TOTEM);

    private static final Pattern STAND = standPattern();
    private static final Pattern REMAINING = Pattern.compile("Remaining: (?:(\\d+)m ?)?(\\d+)s");
    private static final Pattern OWNER = Pattern.compile("Owner: (.+)");

    private static Pattern standPattern() {
        StringBuilder names = new StringBuilder();
        for (Kind kind : KINDS) {
            if (kind.type() == Type.FLARE || kind.type() == Type.TOTEM) continue;
            if (!names.isEmpty()) names.append('|');
            names.append(Pattern.quote(kind.name()));
        }
        return Pattern.compile("(?<![\\p{L}])(" + names + ") (?:(\\d+)m ?)?(\\d+)s(?![\\p{L}])");
    }

    public record Stand(Kind kind, int seconds) {}

    /** The deployable and time on an armour stand's text ("Overflux 59s"), or null. */
    public static Stand stand(String text) {
        Matcher m = STAND.matcher(text);
        if (!m.find()) return null;
        for (Kind kind : KINDS)
            if (kind.name().equals(m.group(1))) return new Stand(kind, seconds(m.group(2), m.group(3)));
        return null;
    }

    /** The deployable an item places (by the item's name), or null. Totems are found by their Owner line instead. */
    public static Kind item(String itemName) {
        String s = itemName.toLowerCase(Locale.ROOT);
        for (Kind kind : KINDS)
            if (kind != TOTEM && s.contains(kind.item().toLowerCase(Locale.ROOT))) return kind;
        return null;
    }

    /** Seconds left from a totem's "Remaining: 2m 30s" line, or -1. */
    public static int remaining(String text) {
        Matcher m = REMAINING.matcher(text);
        return m.find() ? seconds(m.group(1), m.group(2)) : -1;
    }

    private static final Pattern USE_FAILED = Pattern.compile(
            "^(?:This (?:ability|item) is (?:currently )?on cooldown|You do not have enough mana|Not enough mana).*",
            Pattern.CASE_INSENSITIVE);

    /** True for Hypixel's answer to a use that did nothing (cooldown, no mana). */
    public static boolean useFailed(String line) { return USE_FAILED.matcher(line).matches(); }

    /** True if a totem's "Owner: name" line names this player. */
    public static boolean ownedBy(String text, String player) {
        Matcher m = OWNER.matcher(text);
        if (!m.find()) return false;
        String[] words = m.group(1).trim().split(" ");
        return words[words.length - 1].equalsIgnoreCase(player);
    }

    private static int seconds(String min, String sec) {
        try {
            return (min == null ? 0 : Integer.parseInt(min) * 60) + Integer.parseInt(sec);
        } catch (NumberFormatException e) { return 0; }
    }

    public enum Event { SOON, EXPIRED, OUT_OF_RANGE }

    /** One of your own deployables that is running. */
    public static final class Active {
        public final Kind kind;
        public long endAt;
        public boolean away;
        private boolean soonSaid;

        public Active(Kind kind, long endAt) {
            this.kind = kind;
            this.endAt = endAt;
        }

        /** A new time read off the game. Small jumps are ignored; more time again (black holes) re-arms the warning. */
        public void read(long now, int seconds) {
            long end = now + seconds * 1000L;
            if (end > endAt + 2000) soonSaid = false;
            if (Math.abs(end - endAt) > 1500) endAt = end;
        }

        public long left(long now) { return Math.max(0, endAt - now); }

        /**
         * What just happened. {@code distance} is in blocks, or negative when range does not matter.
         * After EXPIRED the caller drops it.
         */
        public List<Event> tick(long now, double distance, long soonMs) {
            List<Event> out = new ArrayList<>(2);
            if (now >= endAt) {
                out.add(Event.EXPIRED);
                return out;
            }
            if (!soonSaid && endAt - now <= soonMs) {
                soonSaid = true;
                out.add(Event.SOON);
            }
            // once out, you have to come a little way back in, so standing on the edge warns only once
            boolean far = distance > (away ? kind.range() - 2 : kind.range());
            if (far && !away) out.add(Event.OUT_OF_RANGE);
            away = far;
            return out;
        }
    }
}
