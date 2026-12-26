package vi.modid.diana;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/**
 * Reads the Diana events that SkyblockOverhaul (SBO) saved for the account that is playing, and merges them into
 * our own mayor terms. Only reads SBO's files, never changes them. No Minecraft code in here.
 *
 * Both mods count the same digs and drops, so nothing is ever added up: of each number the higher one is kept.
 * That also makes it safe to import again later. SBO saves one set per SkyBlock profile, ours is per account, so
 * SBO's profiles are added together first.
 */
public final class SboImport {
    private static final int COMPACT = 160;
    private static final String CLAW = "Ancient Claw", ENCHANTED_CLAW = "Enchanted Ancient Claw",
            GOLD = "Enchanted Gold Ingot", GOLD_BLOCK = "Enchanted Gold Block";

    /** SBO's key -> the name Hypixel's chat uses. Every other key with a number is not an item. */
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();
    /** Drops from someone else's mob, saved apart by SBO. */
    private static final Map<String, String> SHARED = Map.of("Shimmering Wool Ls", "Shimmering Wool", "Manti-core Ls", "Manti-core",
            "ChimeraLs", "Chimera I", "Brain Food LS", "Brain Food", "Looting 7 LS", "Looting VII", "Fateful Stinger Ls", "Fateful Stinger");
    /** Our "mobs since" counters -> SBO's. */
    private static final Map<String, String> SINCE = Map.ofEntries(
            Map.entry("mobs_king", "mobsSinceKing"), Map.entry("kings_wool", "kingSinceWool"),
            Map.entry("mobs_manti", "mobsSinceManti"), Map.entry("manti_core", "mantiSinceCore"),
            Map.entry("manti_stinger", "mantiSinceStinger"), Map.entry("mobs_inq", "mobsSinceInq"),
            Map.entry("inq_chimera", "inqsSinceChim"), Map.entry("mobs_sphinx", "mobsSinceSphinx"),
            Map.entry("sphinx_food", "sphinxSinceFood"), Map.entry("champ_relic", "champsSinceRelic"),
            Map.entry("mino_stick", "minotaursSinceStick"));

    static {
        for (String same : List.of("Griffin Feather", "Mythos Fragment", "Crown of Greed", "Washed-up Souvenir", "Shimmering Wool",
                "Manti-core", "Brain Food", "Fateful Stinger", "Braided Griffin Feather", "Daedalus Stick", "Hilt of Revelations")) {
            ITEMS.put(same, same);
        }
        ITEMS.put("Chimera", "Chimera I");
        ITEMS.put("Looting 7", "Looting VII");
        ITEMS.put("CRETAN_URN", "Cretan Urn");
        ITEMS.put("DWARF_TURTLE_SHELMET", "Dwarf Turtle Shelmet");
        ITEMS.put("ANTIQUE_REMEDIES", "Antique Remedies");
        ITEMS.put("CROCHET_TIGER_PLUSHIE", "Crochet Tiger Plushie");
        ITEMS.put("ENCHANTED_ANCIENT_CLAW", ENCHANTED_CLAW);
        ITEMS.put("ANCIENT_CLAW", CLAW);
        ITEMS.put("MINOS_RELIC", "Minos Relic");
        ITEMS.put("ENCHANTED_GOLD", GOLD);
        ITEMS.put("KING_MINOS_SHARD", "King Minos Shard");
        ITEMS.put("SPHINX_SHARD", "Sphinx Shard");
        ITEMS.put("MINOTAUR_SHARD", "Minotaur Shard");
        ITEMS.put("CRETAN_BULL_SHARD", "Cretan Bull Shard");
        ITEMS.put("HARPY_SHARD", "Harpy Shard");
        ITEMS.put("MINOS_HUNTER_SHARD", "Minos Hunter Shard");
        ITEMS.put("MYTHOLOGICAL_DYE", "Mythological Dye");
        ITEMS.put("MYTH_THE_FISH", "Myth the Fish");
        // not SBO's "Shuriken": that counts the ones you used up, it is not loot
    }

    /** What SBO has: its events by mayor term (election year, the same numbers as ours) and its current streaks. */
    public record Found(TreeMap<Integer, DianaStats> events, Map<String, Long> since) {}

    private SboImport() {}

    /**
     * SBO's folder for this account, or null if there is none. Older SBO versions kept the files straight in config/sbo.
     * Another account's folder is never used.
     */
    public static Path folder(Path configDir, String accountUuid) {
        Path root = configDir.resolve("sbo");
        for (Path dir : List.of(root.resolve(accountUuid.replace("-", "")), root)) {
            if (Files.exists(dir.resolve("pastDianaEvents.json")) || Files.exists(dir.resolve("dianaTrackerMayor.json"))) return dir;
        }
        return null;
    }

    /** @throws IOException or RuntimeException if a file is there but can't be read; nothing has been changed then. */
    public static Found read(Path folder, long now) throws IOException {
        TreeMap<Integer, DianaStats> events = new TreeMap<>();
        Map<String, Long> burrows = new LinkedHashMap<>(); // per SkyBlock profile
        for (var profile : profiles(folder.resolve("pastDianaEvents.json")).entrySet()) {
            JsonElement list = profile.getValue().get("events");
            for (JsonElement e : list instanceof JsonArray a ? a : new JsonArray()) {
                if (e.isJsonObject()) take(events, burrows, profile.getKey(), e.getAsJsonObject(), now);
            }
        }
        for (var profile : profiles(folder.resolve("dianaTrackerMayor.json")).entrySet()) {
            take(events, burrows, profile.getKey(), profile.getValue(), now);
        }

        // the streaks can't be added up, so take the profile that did the most Diana
        String main = burrows.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
        JsonObject stats = main == null ? null : profiles(folder.resolve("dianaStats.json")).get(main);
        Map<String, Long> since = new LinkedHashMap<>();
        if (stats != null) SINCE.forEach((ours, sbo) -> { if (stats.has(sbo)) since.put(ours, num(stats, sbo)); });
        return new Found(events, since);
    }

    private static Map<String, JsonObject> profiles(Path file) throws IOException {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        if (!Files.exists(file)) return out;
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        if (root.get("profiles") instanceof JsonObject all) {
            for (var e : all.entrySet()) if (e.getValue().isJsonObject()) out.put(e.getKey(), e.getValue().getAsJsonObject());
        } else {
            out.put("", root); // older SBO versions didn't split by profile
        }
        return out;
    }

    private static void take(Map<Integer, DianaStats> events, Map<String, Long> burrows, String profile, JsonObject event, long now) {
        int year = (int) num(event, "year");
        if (year <= 0 || year > SkyBlockTime.electionYear(now)) return;
        DianaStats s = convert(event);
        if (s.burrows == 0 && s.mobTotal() == 0 && s.items.isEmpty()) return;
        s.firstMs = SkyBlockTime.termEndMs(year - 1);
        s.lastMs = Math.max(s.firstMs, num(event, "lastTrackedAt"));
        events.computeIfAbsent(year, k -> new DianaStats()).addAll(s);
        burrows.merge(profile, s.burrows, Long::sum);
    }

    private static DianaStats convert(JsonObject event) {
        DianaStats s = new DianaStats();
        JsonObject items = event.get("items") instanceof JsonObject o ? o : new JsonObject();
        JsonObject mobs = event.get("mobs") instanceof JsonObject o ? o : new JsonObject();
        ITEMS.forEach((key, name) -> { if (num(items, key) > 0) s.addItem(name, num(items, key)); });
        SHARED.forEach((key, name) -> {
            long n = num(items, key);
            if (n <= 0) return;
            s.addItem(name, n);
            s.lootShared.merge(name, n, Long::sum);
        });
        for (String mob : DianaChat.MOBS) {
            long n = num(mobs, mob.equals("Siamese Lynx") ? "Siamese Lynxes" : mob);
            if (n > 0) s.mobs.put(mob, n);
        }
        s.burrows = num(items, "Total Burrows");
        s.activeMs = num(items, "time");
        s.crownCoins = num(items, "CoA Coins");
        // "coins" is meant to be treasure + scavenger + fish, but SBO skips some when two come at once
        s.bonusCoins = num(items, "scavengerCoins") + num(items, "fishCoins");
        s.burrowCoins = Math.max(0, num(items, "coins") - s.bonusCoins);
        return s;
    }

    /** 0 for anything missing or below zero (SBO writes -1 for "never"). */
    private static long num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? Math.max(0, e.getAsLong()) : 0;
    }

    /**
     * Raises our numbers to SBO's where SBO saw more. What only we count (treasures, crowns, other drops) stays.
     * @param sameItem turns the ways an item's name is written into one ("Enchanted Book (Chimera 1)" -> "Chimera I")
     */
    static void merge(DianaStats ours, DianaStats sbo, UnaryOperator<String> sameItem) {
        ours.sbo = true;
        if (!ours.started()) ours.sboOnly = true;
        else if (ours.burrows == 0 && ours.items.isEmpty()) ours.sboOnly = true;

        // Before SBO knew the crown it wrote down treasure coins the crown had taken; those are in our crown coins already.
        long eaten = sbo.crownCoins > 0 ? 0 : ours.crownSources.values().stream()
                .mapToLong(m -> m.getOrDefault(DianaTracker.SOURCE_TREASURE, 0L)).sum();
        ours.burrowCoins = Math.max(ours.burrowCoins, sbo.burrowCoins - eaten);
        ours.bonusCoins = Math.max(ours.bonusCoins, sbo.bonusCoins);
        ours.crownCoins = Math.max(ours.crownCoins, sbo.crownCoins);
        ours.burrows = Math.max(ours.burrows, sbo.burrows);
        ours.activeMs = Math.max(ours.activeMs, sbo.activeMs);
        sbo.mobs.forEach((mob, n) -> ours.mobs.merge(mob, n, Math::max));
        sbo.lootShared.forEach((item, n) -> ours.lootShared.merge(item, n, Math::max));

        // claws and gold turn into their enchanted form in the sacks, so compare each pair as one amount
        pair(ours, sbo, CLAW, ENCHANTED_CLAW);
        pair(ours, sbo, GOLD, GOLD_BLOCK);
        for (var e : sbo.items.entrySet()) {
            String name = e.getKey();
            if (name.equals(CLAW) || name.equals(ENCHANTED_CLAW) || name.equals(GOLD)) continue;
            List<String> written = new ArrayList<>();
            long have = 0;
            for (var o : ours.items.entrySet()) {
                if (!DianaChat.norm(sameItem.apply(o.getKey())).equals(DianaChat.norm(name))) continue;
                written.add(o.getKey());
                have += o.getValue();
            }
            if (have >= e.getValue()) continue;
            written.forEach(ours.items::remove);
            ours.items.put(name, e.getValue());
        }
        if (ours.firstMs == 0 || sbo.firstMs < ours.firstMs) ours.firstMs = sbo.firstMs;
        ours.lastMs = Math.max(ours.lastMs, sbo.lastMs);
    }

    private static void pair(DianaStats ours, DianaStats sbo, String small, String big) {
        if (worth(sbo, small, big) <= worth(ours, small, big)) return;
        for (String name : List.of(small, big)) {
            long n = sbo.items.getOrDefault(name, 0L);
            if (n > 0) ours.items.put(name, n);
            else ours.items.remove(name);
        }
    }

    private static long worth(DianaStats s, String small, String big) {
        return s.items.getOrDefault(small, 0L) + COMPACT * s.items.getOrDefault(big, 0L);
    }
}
