package vi.modid.foraging;

import java.util.LinkedHashMap;
import java.util.Map;

/** One pile of foraging numbers for one island (Galatea, Torrhus Canyon or The Park). Plain fields for Gson. */
public final class ForagingStats {
    public long activeMs;
    public long gifts;                                           // Tree Gifts received
    public long hotfXp, foragingXp;
    public Map<String, Long> items = new LinkedHashMap<>();      // item -> amount gained (sacks + inventory)
    public Map<String, Long> trees = new LinkedHashMap<>();      // tree type -> trees you helped cut
    public Map<String, Double> wholeTrees = new LinkedHashMap<>(); // tree type -> sum of your % / 100
    public Map<String, Long> whispers = new LinkedHashMap<>();   // "Forest Whispers" / "Desert Whispers" -> amount
    public Map<String, Long> bonus = new LinkedHashMap<>();      // Tree Gift bonus drops
    public Map<String, Long> mobs = new LinkedHashMap<>();       // phantoms etc. that fell from trees
    public long firstMs, lastMs;

    public void touch(long now) {
        if (firstMs == 0) firstMs = now;
        lastMs = now;
    }

    public boolean started() { return firstMs != 0; }

    public long treeTotal() { return trees.values().stream().mapToLong(Long::longValue).sum(); }
    public double wholeTreeTotal() { return wholeTrees.values().stream().mapToDouble(Double::doubleValue).sum(); }

    public void fixNulls() {
        if (items == null) items = new LinkedHashMap<>();
        if (trees == null) trees = new LinkedHashMap<>();
        if (wholeTrees == null) wholeTrees = new LinkedHashMap<>();
        if (whispers == null) whispers = new LinkedHashMap<>();
        if (bonus == null) bonus = new LinkedHashMap<>();
        if (mobs == null) mobs = new LinkedHashMap<>();
        for (Map<String, ?> m : java.util.List.of(items, trees, wholeTrees, whispers, bonus, mobs)) {
            m.values().removeIf(java.util.Objects::isNull);
        }
    }
}
