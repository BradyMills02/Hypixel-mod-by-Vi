package vi.modid.itemsearch;

import com.google.gson.Gson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vi.modid.core.SafeFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The items you still want, with how many. Saved after every change. */
public final class ShoppingList {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    private static final Gson GSON = new Gson();
    public static final long MAX = 1_000_000_000L;

    public static final class Entry {
        public String key, name;
        public long amount;

        public Entry(String key, String name, long amount) {
            this.key = key;
            this.name = name;
            this.amount = amount;
        }
    }

    private static final class Data { List<Entry> items = new ArrayList<>(); }

    private Data data = new Data();
    private Path file;

    public void load(Path path) {
        file = path;
        Data read = SafeFiles.readJson(path, GSON, Data.class, LOGGER);
        data = new Data();
        if (read == null || read.items == null) return;
        for (Entry e : read.items) {
            if (e == null || e.key == null || e.name == null) continue;
            e.amount = clamp(e.amount);
            data.items.add(e);
        }
    }

    public List<Entry> entries() { return data.items; }

    /** Adding something already listed adds to its amount. */
    public void add(String key, String name, long amount) {
        for (Entry e : data.items) {
            if (e.key.equals(key)) {
                e.amount = clamp(e.amount + clamp(amount));
                save();
                return;
            }
        }
        data.items.add(new Entry(key, name, clamp(amount)));
        save();
    }

    public void change(Entry e, long by) {
        e.amount = clamp(e.amount + by);
        save();
    }

    public void remove(Entry e) {
        if (data.items.remove(e)) save();
    }

    private static long clamp(long n) { return Math.max(1, Math.min(MAX, n)); }

    private void save() {
        if (file == null) return;
        try {
            SafeFiles.write(file, GSON.toJson(data));
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", file, e);
        }
    }
}
