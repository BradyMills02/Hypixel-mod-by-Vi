package vi.modid.pets;

import vi.modid.core.Profiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** The pets the wheel has seen and the wheels you have set up, saved per SkyBlock profile in skyhub_pet_wheel.json. */
public final class PetWheelStore {
    public static final int PER_PAGE = 6;
    /** Islands a wheel can be set to show on, as the tab list names them. */
    public static final List<String> ISLANDS = List.of("Hub", "Private Island", "Garden", "The Farming Islands",
            "Gold Mine", "Deep Caverns", "Dwarven Mines", "Crystal Hollows", "Mineshaft", "Spider's Den",
            "The End", "Crimson Isle", "Kuudra", "The Park", "Galatea", "Torrhus Canyon", "Backwater Bayou",
            "Dungeon Hub", "Catacombs", "The Rift", "Jerry's Workshop");

    public static final class Pet {
        public String key, name, skin;
        public int level;
        public String skill = "";
        public boolean favourite;
        public int page; // of the Pets menu it was last seen on
    }

    public static final class Wheel {
        public String name = "";
        public List<String> islands = new ArrayList<>();
        public List<String> pets = new ArrayList<>(); // pet keys, in wheel order
    }

    private static final class Data {
        Map<String, Pet> pets = new LinkedHashMap<>();
        List<Wheel> wheels = new ArrayList<>();
        String equipped = "";
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Data data = new Data();
    private static Path file;

    private PetWheelStore() {}

    public static void init() { Profiles.store(PetWheelStore::save, PetWheelStore::load); }

    private static void load() {
        file = Profiles.file("skyhub_pet_wheel.json");
        Data loaded = SafeFiles.readJson(file, GSON, Data.class, LOGGER);
        if (loaded == null) {
            data = new Data();
            starters();
            return;
        }
        if (loaded.pets == null) loaded.pets = new LinkedHashMap<>();
        if (loaded.wheels == null) loaded.wheels = new ArrayList<>();
        if (loaded.equipped == null) loaded.equipped = "";
        loaded.pets.values().removeIf(p -> p == null || p.name == null || p.key == null);
        for (Pet p : loaded.pets.values()) if (p.skill == null) p.skill = "";
        loaded.wheels.removeIf(Objects::isNull);
        for (Wheel w : loaded.wheels) {
            if (w.name == null) w.name = "Wheel";
            if (w.islands == null) w.islands = new ArrayList<>();
            if (w.pets == null) w.pets = new ArrayList<>();
            w.islands.removeIf(Objects::isNull);
            w.pets.removeIf(Objects::isNull);
        }
        data = loaded;
    }

    private static void starters() {
        starter("Mining", "Gold Mine", "Deep Caverns", "Dwarven Mines", "Crystal Hollows", "Mineshaft");
        starter("Farming", "Garden", "The Farming Islands");
        starter("Dungeons", "Dungeon Hub", "Catacombs");
        starter("Fishing", "Backwater Bayou");
        starter("Foraging", "The Park", "Galatea", "Torrhus Canyon");
    }

    private static void starter(String name, String... islands) {
        Wheel w = new Wheel();
        w.name = name;
        w.islands.addAll(List.of(islands));
        data.wheels.add(w);
    }

    public static void save() {
        if (file == null) return;
        try {
            SafeFiles.write(file, GSON.toJson(data));
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }

    public static List<Wheel> wheels() { return data.wheels; }
    public static Map<String, Pet> pets() { return data.pets; }
    public static Pet pet(String key) { return data.pets.get(key); }
    public static String equipped() { return data.equipped; }

    public static void setEquipped(String name) {
        if (name.equals(data.equipped)) return;
        data.equipped = name;
        save();
    }

    /** Records a pet seen in the menu. Returns true if anything changed. */
    public static boolean seen(String key, String name, int level, String skin, String skill, boolean favourite) {
        Pet p = data.pets.get(key);
        if (p != null && p.level == level && name.equals(p.name) && Objects.equals(skin, p.skin)
                && skill.equals(p.skill) && p.favourite == favourite) return false;
        if (p == null) {
            p = new Pet();
            p.key = key;
            data.pets.put(key, p);
        }
        p.name = name;
        p.level = level;
        p.skill = skill;
        p.favourite = favourite;
        if (skin != null) p.skin = skin;
        return true;
    }

    public static boolean seenOnPage(String key, int page) {
        Pet p = data.pets.get(key);
        if (p == null || p.page == page) return false;
        p.page = page;
        return true;
    }

    /** Forgets the learned pets; the wheels keep their islands. */
    public static void forgetPets() {
        data.pets.clear(); // the wheels keep their lists: relearned pets have the same keys
        save();
    }

    /** The wheels set to show on this island, or every wheel when none is (so R always opens something). */
    public static List<Wheel> forIsland(String island) {
        String here = island.toLowerCase(Locale.ROOT);
        List<Wheel> out = new ArrayList<>();
        if (!here.isEmpty()) {
            for (Wheel w : data.wheels) {
                if (w.islands.stream().anyMatch(i -> here.contains(i.toLowerCase(Locale.ROOT)))) out.add(w);
            }
        }
        return out.isEmpty() ? data.wheels : out;
    }
}
