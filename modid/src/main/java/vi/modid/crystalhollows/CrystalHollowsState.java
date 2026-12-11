package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Shared Crystal Hollows knowledge, updated once per tick: are we in the Hollows, where are the
 * Kalhuiki door guardians, did the Jungle Key leave our inventory, which crystals did we pick up and where.
 * Resets whenever the world object changes (i.e. a new lobby).
 */
public final class CrystalHollowsState {
    public static final String[] CRYSTALS = {"Amethyst", "Jade", "Amber", "Sapphire", "Topaz"};
    public static final String GUARDIAN_NAME = "kalhuiki door guardian";
    private static final int SETTLE_TICKS = 60;

    public interface Listener {
        void onKeyHandedIn();
        void onCrystalCollected(String crystal, Vec3 pos);
        void onLobbyChange();
    }

    private final List<Listener> listeners = new ArrayList<>();
    private final Map<UUID, Vec3> guards = new LinkedHashMap<>();
    private final Map<String, Vec3> crystalPos = new LinkedHashMap<>();
    private final int[] crystalCounts = new int[CRYSTALS.length];
    private ClientLevel lastLevel;
    private int ticks;
    private boolean inCH, keyHeld, baseline;

    public void addListener(Listener l) { listeners.add(l); }

    public boolean inCrystalHollows() { return inCH; }
    public Map<String, Vec3> crystalPositions() { return crystalPos; }
    public List<Vec3> guardians() { return new ArrayList<>(guards.values()); }
    public boolean allCrystalsKnown() { return crystalPos.size() == CRYSTALS.length; }

    public void forgetCrystals() { crystalPos.clear(); }

    public void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) { lastLevel = null; inCH = false; return; }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            ticks = 0; baseline = false; keyHeld = false;
            guards.clear(); crystalPos.clear();
            java.util.Arrays.fill(crystalCounts, 0);
            for (Listener l : listeners) l.onLobbyChange();
        }
        ticks++;

        Vec3 p = mc.player.position();
        inCH = p.x >= 200 && p.x <= 826 && p.z >= 200 && p.z <= 826 && p.y >= 25 && p.y <= 192;
        if (!inCH) return;

        if (ticks % 10 == 0) scanGuards(mc);
        if (ticks % 4 == 0) scanInventory(mc, p);
    }

    private void scanGuards(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            String n = nameOf(e);
            if (n != null && n.toLowerCase(Locale.ROOT).contains(GUARDIAN_NAME)) guards.put(e.getUUID(), e.position());
        }
    }

    private static String nameOf(Entity e) {
        try {
            var c = e.getCustomName();
            if (c != null) return c.getString();
            return e.getName().getString();
        } catch (RuntimeException ex) { return null; }
    }

    private void scanInventory(Minecraft mc, Vec3 p) {
        var inv = mc.player.getInventory();
        int[] counts = new int[CRYSTALS.length];
        boolean key = false;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String n = st.getHoverName().getString().toLowerCase(Locale.ROOT);
            if (n.contains("jungle key")) key = true;
            if (!n.contains("crystal")) continue;
            for (int c = 0; c < CRYSTALS.length; c++) {
                if (n.contains(CRYSTALS[c].toLowerCase(Locale.ROOT))) counts[c] += st.getCount();
            }
        }

        if (!baseline) { // let the inventory sync after joining before we trust it
            if (ticks >= SETTLE_TICKS) {
                baseline = true;
                keyHeld = key;
                System.arraycopy(counts, 0, crystalCounts, 0, counts.length);
            }
            return;
        }

        if (keyHeld && !key) for (Listener l : listeners) l.onKeyHandedIn();
        keyHeld = key;

        for (int c = 0; c < CRYSTALS.length; c++) {
            if (counts[c] > crystalCounts[c]) {
                String name = CRYSTALS[c];
                crystalPos.putIfAbsent(name, p);
                for (Listener l : listeners) l.onCrystalCollected(name, p);
            }
            crystalCounts[c] = counts[c];
        }
    }
}
