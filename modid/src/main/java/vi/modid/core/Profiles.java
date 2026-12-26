package vi.modid.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps stats and trackers apart per SkyBlock profile. Each profile has its own folder config/skyhub_profiles/ID with
 * the files in {@link #FILES}; settings, prices, waypoints and routes stay in config/ and are shared.
 *
 * <p>Whatever keeps such a file calls {@link #store} with how to save and how to load it. Loading must start from
 * nothing, because a profile you play for the first time has no files yet. Plain Java.
 */
public final class Profiles {
    /** Every file that belongs to one profile. Files from before 0.35.0 are moved into a profile's folder by this list. */
    static final List<String> FILES = List.of(
            "skyhub_minions.json",
            "skyhub_mining_periods.json",
            "skyhub_hunting_periods.json",
            "skyhub_shards.json",
            "skyhub_shard_planner_stats.json",
            "skyhub_lodestone_attribute_shards.json",
            "skyhub_diana.json",
            "skyhub_diana.before-sbo.json",
            "skyhub_diana_periods.json",
            "skyhub_diana_since.json",
            "skyhub_burrow_speed.json",
            "skyhub_burrow_travel.json",
            "skyhub_fishing.json",
            "skyhub_fishing_periods.json",
            "skyhub_foraging.json",
            "skyhub_foraging_periods.json",
            "skyhub_slayer.json",
            "skyhub_slayer_periods.json",
            "skyhub_kuudra.json",
            "skyhub_kuudra_profit.json",
            "skyhub_kuudra_pet.json",
            "skyhub_dungeons.json",
            "skyhub_dungeon_profit.json",
            "skyhub_kismet.json",
            "skyhub_lodestone_dungeons_rng_meter.json",
            "skyhub_nucleus_periods.json",
            "skyhub_chest_loot_periods.json",
            "skyhub_lodestone_glacite_ore.json",
            "skyhub_lodestone_glacite_corpse.json",
            "skyhub_lodestone_inferno_confirmed.json",
            "skyhub_lodestone_inferno_fuel_expiry.json",
            "skyhub_lodestone_inferno_fuel_log.json",
            "skyhub_lodestone_inferno_fuel_spent.json",
            "skyhub_lodestone_inferno_slots.json",
            "skyhub_rift.json",
            "skyhub_split_or_steal.json",
            "skyhub_pet_wheel.json",
            "skyhub_shopping_list.json",
            "skyhub_profit_days.json",
            "skyhub_greenhouse.json");

    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String BACKUP = "before_profiles";

    public enum Change { SAME, SWITCHED, OLD_DATA_MOVED, FAILED }

    private record Store(Runnable save, Runnable load) {}

    private static final class State {
        /** The profile played last, "" until Hypixel has named one. */
        String last = "";
        /** The profile that got the files from before profiles were kept apart, "" if there were none. */
        String oldDataOwner = "";
        /** True until the player was told where the old files went. */
        boolean tellOwner;
        Map<String, String> names = new LinkedHashMap<>();
    }

    private static final List<Store> STORES = new ArrayList<>();
    private static State state = new State();
    private static Path config, root;
    private static boolean switched, hadOldFiles;

    private Profiles() {}

    /** Call before anything loads its files. */
    public static synchronized void init(Path configDir) {
        config = configDir;
        root = configDir.resolve("skyhub_profiles");
        STORES.clear();
        switched = false;
        State read = SafeFiles.readJson(root.resolve("profiles.json"), GSON, State.class, LOGGER);
        state = read == null ? new State() : read;
        if (!isId(state.last)) state.last = "";
        if (state.oldDataOwner == null) state.oldDataOwner = "";
        if (state.names == null) state.names = new LinkedHashMap<>();
        if (!state.last.isEmpty()) {
            makeFolder();
            return;
        }
        hadOldFiles = FILES.stream().anyMatch(f -> Files.exists(config.resolve(f)));
        // the cake and cookie timers already remembered the profile played last, so the old files are most likely its
        String id = lastPlayedBefore();
        if (isId(id) && moveOldFiles(id)) {
            state.last = id;
            saveState();
        }
    }

    /** Where the current profile keeps this file. Ask again on every load, it changes with the profile. */
    public static synchronized Path file(String name) {
        if (!FILES.contains(name)) throw new IllegalArgumentException(name + " is missing from Profiles.FILES");
        return state.last.isEmpty() ? config.resolve(name) : root.resolve(state.last).resolve(name);
    }

    /** Adds something that is kept per profile, and loads it. On a switch every save runs before any load. */
    public static synchronized void store(Runnable save, Runnable load) {
        STORES.add(new Store(save, load));
        load.run();
    }

    /** True while loading because you went from one profile to another, false for the first load of the game. */
    public static boolean switched() { return switched; }

    /** Hypixel says which profile you are on after every server change. name may be "". */
    public static synchronized Change playing(String id, String name) {
        if (!isId(id)) return Change.SAME;
        boolean renamed = !name.isEmpty() && !name.equals(state.names.get(id));
        if (renamed) state.names.put(id, name);
        if (id.equals(state.last)) {
            if (renamed) saveState();
            return Change.SAME;
        }
        saveAll();
        boolean first = state.last.isEmpty();
        if (first && !moveOldFiles(id)) return Change.FAILED;
        LOGGER.info("[profiles] {} -> {} ({})", state.last, id, name);
        state.last = id;
        saveState();
        loadAll(!first);
        return first ? Change.OLD_DATA_MOVED : Change.SWITCHED;
    }

    /** The name of the profile that got the old files, once, while the player still has to be told. Otherwise null. */
    public static synchronized String takeOwnerNotice() {
        if (!state.tellOwner) return null;
        state.tellOwner = false;
        saveState();
        return name(state.oldDataOwner);
    }

    public static synchronized String currentName() { return name(state.last); }

    private static String name(String id) {
        String n = state.names.getOrDefault(id, "");
        return n == null || n.isEmpty() ? "the profile you played last" : n;
    }

    public enum Claim { DONE, ALREADY_HERE, NOTHING_OLD, NO_PROFILE, FAILED }

    /** For old files that went to the wrong profile: this profile and that one trade everything they have. */
    public static synchronized Claim claimOldData() {
        if (state.last.isEmpty()) return Claim.NO_PROFILE;
        if (state.oldDataOwner.isEmpty()) return Claim.NOTHING_OLD;
        if (state.oldDataOwner.equals(state.last)) return Claim.ALREADY_HERE;
        saveAll();
        Path here = root.resolve(state.last), there = root.resolve(state.oldDataOwner), aside = root.resolve("swapping");
        try {
            Files.createDirectories(here);
            Files.createDirectories(there);
            Files.move(here, aside);
            try {
                Files.move(there, here);
            } catch (IOException e) {
                Files.move(aside, here);
                throw e;
            }
            Files.move(aside, there);
        } catch (IOException e) {
            LOGGER.warn("Could not trade the saved data of two profiles", e);
            return Claim.FAILED;
        }
        state.oldDataOwner = state.last;
        state.tellOwner = false;
        saveState();
        loadAll(true);
        return Claim.DONE;
    }

    // ------------------------------------------------------------------ files

    /**
     * Copies the files from before profiles were kept apart into this profile's folder, then puts the originals in
     * a backup folder. Nothing is ever deleted. False if the copying failed: then everything stays as it was.
     */
    private static boolean moveOldFiles(String id) {
        List<Path> old = new ArrayList<>();
        for (String name : FILES) if (Files.exists(config.resolve(name))) old.add(config.resolve(name));
        Path to = root.resolve(id);
        try {
            Files.createDirectories(to);
            for (Path file : old) Files.copy(file, to.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("Could not copy the saved trackers to {}, keeping them where they are", to, e);
            return false;
        }
        if (old.isEmpty()) return true;
        if (hadOldFiles) { // otherwise they were only written this session, before the profile was known
            state.oldDataOwner = id;
            state.tellOwner = true;
        }
        try {
            Path backup = Files.createDirectories(root.resolve(BACKUP));
            for (Path file : old) Files.move(file, backup.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("Could not put the old tracker files in the backup folder", e); // harmless, they are not read anymore
        }
        LOGGER.info("[profiles] moved {} saved files to profile {}", old.size(), id);
        return true;
    }

    private static final class Cakes { String lastProfile; }
    private static final class Buffs { String last; }

    private static String lastPlayedBefore() {
        Cakes cakes = SafeFiles.readJson(config.resolve("skyhub_cakes.json"), GSON, Cakes.class, LOGGER);
        if (cakes != null && isId(cakes.lastProfile)) return cakes.lastProfile;
        Buffs buffs = SafeFiles.readJson(config.resolve("skyhub_buffs.json"), GSON, Buffs.class, LOGGER);
        return buffs == null ? "" : buffs.last;
    }

    /** It becomes a folder name, so nothing but a real ID gets through. */
    private static boolean isId(String id) { return id != null && id.matches("[0-9a-fA-F-]{32,36}"); }

    private static void saveState() {
        try {
            Files.createDirectories(root);
            SafeFiles.write(root.resolve("profiles.json"), GSON.toJson(state));
        } catch (IOException e) {
            LOGGER.warn("Could not save the list of profiles", e);
        }
    }

    private static void saveAll() {
        for (Store s : STORES) run(s.save());
    }

    private static void loadAll(boolean otherProfile) {
        makeFolder();
        switched = otherProfile;
        for (Store s : STORES) run(s.load());
        switched = false;
    }

    /** Saving a file does not make its folder. */
    private static void makeFolder() {
        try { Files.createDirectories(root.resolve(state.last)); }
        catch (IOException e) { LOGGER.warn("Could not make a folder for profile {}", state.last, e); }
    }

    private static void run(Runnable r) {
        try { r.run(); }
        catch (RuntimeException e) { LOGGER.warn("A tracker failed while changing profile", e); }
    }
}
