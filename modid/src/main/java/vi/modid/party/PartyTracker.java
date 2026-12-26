package vi.modid.party;

import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who is in your party. Two sources, used together:
 *  - the Hypixel Mod API's party info (exact UUIDs), when that mod is installed, and
 *  - Hypixel's party chat lines (/party list, joins, leaves, kicks, disbands, party chat).
 *
 * Nothing here sends a chat command. The only thing sent to the server is the Mod API's own
 * "party info" request, which is what that API is for.
 */
public final class PartyTracker {
    private static final Set<String> names = new HashSet<>();   // lowercase usernames
    private static final Set<UUID> uuids = new HashSet<>();
    private static PartyGlowFeature feature;
    /** Set when a chat line says the party changed; the Mod API is asked again a moment later. */
    private static long refreshAt = 0;
    private static long lastRequest = 0;

    // Rank prefix like "[MVP+] " or "[YOUTUBE] ", then a Minecraft username.
    private static final String NAME = "(?:\\[[^\\]]+\\] )?([A-Za-z0-9_]{1,16})";
    private static final Pattern JOINED = Pattern.compile("^" + NAME + " joined the party\\.$");
    private static final Pattern YOU_JOINED = Pattern.compile("^You have joined " + NAME + "'s? party!$");
    private static final Pattern PARTYING_WITH = Pattern.compile("^You'll be partying with: (.+)$");
    private static final Pattern LEFT = Pattern.compile("^" + NAME + " has left the party\\.$");
    private static final Pattern REMOVED = Pattern.compile("^" + NAME + " has been removed from the party\\.$");
    private static final Pattern KICKED_OFFLINE = Pattern.compile("^Kicked " + NAME + " because they were offline\\.$");
    private static final Pattern DISCONNECT_REMOVED = Pattern.compile("^" + NAME + " was removed from your party because they disconnected\\.?$");
    private static final Pattern TRANSFERRED = Pattern.compile("^The party was transferred to " + NAME + " by " + NAME + "$");
    private static final Pattern TRANSFERRED_LEFT = Pattern.compile("^The party was transferred to " + NAME + " because " + NAME + " left\\.?$");
    private static final Pattern PARTY_FINDER = Pattern.compile("^Party Finder > " + NAME + " joined the (?:dungeon )?group!.*$");
    private static final Pattern PARTY_CHAT = Pattern.compile("^Party > " + NAME + ": .*$");
    private static final Pattern LIST_HEADER = Pattern.compile("^Party Members \\(\\d+\\)$");
    private static final Pattern LIST_LINE = Pattern.compile("^Party (?:Leader|Moderators|Members): (.+)$");
    private static final Pattern NAME_IN_LIST = Pattern.compile(NAME + " ?●");

    private PartyTracker() {}

    static void init(PartyGlowFeature f) { feature = f; }

    public static boolean isMember(UUID uuid, String name) {
        return uuids.contains(uuid) || (name != null && names.contains(name.toLowerCase(Locale.ROOT)));
    }

    public static boolean isEmpty() { return names.isEmpty() && uuids.isEmpty(); }

    public static Set<String> names() { return Collections.unmodifiableSet(names); }

    public static void clear() {
        boolean had = !isEmpty();
        names.clear();
        uuids.clear();
        if (had) note("Party list cleared.");
    }

    /** Settings button: ask the Mod API straight away. */
    public static void requestRefreshNow() {
        if (!PartyModApi.available()) {
            Chat.say("Install the Hypixel Mod API mod for automatic party info, or type /party list.");
            return;
        }
        lastRequest = 0;
        refreshAt = System.currentTimeMillis();
    }

    /** After (re)joining Hypixel: ask the Mod API once things have settled. */
    static void requestRefreshSoon() {
        if (PartyModApi.available()) refreshAt = System.currentTimeMillis() + 2000;
    }

    /** Called every client tick: sends a debounced Mod API party request when one is due. */
    static void tick() {
        if (refreshAt == 0) return;
        long now = System.currentTimeMillis();
        if (now < refreshAt || now - lastRequest < 5000) return;
        refreshAt = 0;
        lastRequest = now;
        PartyModApi.requestPartyInfo();
    }

    private static void scheduleRefresh() {
        if (PartyModApi.available()) refreshAt = System.currentTimeMillis() + 1500;
    }

    /** Mod API answer: replaces the whole list, it's the most reliable source. */
    static void setFromModApi(boolean inParty, Set<UUID> members) {
        uuids.clear();
        names.clear();
        if (inParty) uuids.addAll(members);
        log("Mod API party info: inParty=" + inParty + " members=" + members.size());
        note(inParty ? "Party has " + members.size() + " members (from Hypixel Mod API)." : "You're not in a party.");
    }

    /** Called with every chat line, colour codes already stripped. */
    static void onChat(String line) {
        if (line.isEmpty()) return;
        Matcher m;
        if ((m = PARTY_CHAT.matcher(line)).matches()) { add(m.group(1)); return; }

        boolean partyLine = line.contains("party") || line.contains("Party");
        if (!partyLine) return;
        log("chat: " + line);

        if ((m = JOINED.matcher(line)).matches()) { add(m.group(1)); scheduleRefresh(); return; }
        if ((m = YOU_JOINED.matcher(line)).matches()) { clearSilently(); add(m.group(1)); scheduleRefresh(); return; }
        if ((m = PARTYING_WITH.matcher(line)).matches()) {
            for (String part : m.group(1).split(",")) {
                Matcher n = Pattern.compile("^\\s*" + NAME + "\\s*$").matcher(part);
                if (n.matches()) add(n.group(1));
            }
            return;
        }
        if ((m = LEFT.matcher(line)).matches()
                || (m = REMOVED.matcher(line)).matches()
                || (m = KICKED_OFFLINE.matcher(line)).matches()
                || (m = DISCONNECT_REMOVED.matcher(line)).matches()) {
            remove(m.group(1));
            scheduleRefresh();
            return;
        }
        if ((m = TRANSFERRED.matcher(line)).matches()) { add(m.group(1)); add(m.group(2)); return; }
        if ((m = TRANSFERRED_LEFT.matcher(line)).matches()) { add(m.group(1)); remove(m.group(2)); scheduleRefresh(); return; }
        if ((m = PARTY_FINDER.matcher(line)).matches()) { add(m.group(1)); scheduleRefresh(); return; }
        if (LIST_HEADER.matcher(line).matches()) { clearSilently(); return; }
        if ((m = LIST_LINE.matcher(line)).matches()) {
            Matcher n = NAME_IN_LIST.matcher(m.group(1));
            while (n.find()) add(n.group(1));
            return;
        }
        if (line.equals("You left the party.")
                || line.equals("You are not currently in a party.")
                || line.equals("You are not in a party.")
                || line.startsWith("The party was disbanded")
                || line.endsWith("has disbanded the party!")
                || line.startsWith("You have been kicked from the party")) {
            clear();
        }
    }

    private static void clearSilently() { names.clear(); uuids.clear(); }

    private static void add(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (names.add(key)) note(name + " added to party list.");
    }

    private static void remove(String name) {
        if (names.remove(name.toLowerCase(Locale.ROOT))) note(name + " removed from party list.");
        // Their UUID (if the Mod API gave it) goes when the refresh answer arrives.
    }

    private static void note(String msg) {
        if (feature != null && feature.chatNotes.get()) Chat.say(msg);
    }

    static void log(String msg) {
        if (feature != null && feature.debug.get()) SkyHubClient.LOGGER.info("[PartyGlow] {}", msg);
    }
}
