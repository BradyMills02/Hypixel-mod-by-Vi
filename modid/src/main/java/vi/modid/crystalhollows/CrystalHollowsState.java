package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;
import vi.modid.lodestone.HypixelLocation;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared Crystal Hollows knowledge: are we in the Hollows, where are the Kalhuiki door guardians, did we hand in
 * the Jungle Key, which crystals did we pick up and where. Crystal data belongs to one server id (read from the
 * sidebar): warping out and back to the same lobby keeps it, any other lobby (or an unreadable id) clears it.
 */
public final class CrystalHollowsState {
    public static final String[] CRYSTALS = {"Amethyst", "Jade", "Amber", "Sapphire", "Topaz"};
    public static final String GUARDIAN_NAME = "kalhuiki door guardian";
    private static final String DOOR_OPENING = "[NPC] Kalhuiki Door Guardian: A Jungle Key! I will open the door";
    private static final String ISLAND = "Crystal Hollows";
    private static final Pattern SERVER_ID = Pattern.compile("^\\d\\d/\\d\\d/\\d\\d\\s+([mM]\\w+)");
    private static final int SETTLE_TICKS = 60, ID_GIVE_UP_TICKS = 200;
    private static final int SAME_PICKUP_TICKS = 600;
    private static final double KEY_HAND_IN_RANGE = 7;

    public interface Listener {
        default void onKeyHandedIn() {}
        default void onCrystalCollected(String crystal, Vec3 pos) {}
        default void onLobbyChange() {}
    }

    private static final class Guard {
        Vec3 pos;
        boolean fromNpc; // position taken from the NPC body, not from a floating name tag
        Guard(Vec3 pos, boolean fromNpc) { this.pos = pos; this.fromNpc = fromNpc; }
    }

    private final List<Listener> listeners = new ArrayList<>();
    private final List<Guard> guards = new ArrayList<>();
    private final Map<String, Vec3> crystalPos = new LinkedHashMap<>();
    private final Map<String, Integer> lastPickup = new LinkedHashMap<>();
    private final int[] crystalCounts = new int[CRYSTALS.length];
    private final CrystalChat crystalChat = new CrystalChat();
    private ClientLevel lastLevel;
    private String dataLobby; // server id the crystal data belongs to
    private int ticks, clock;
    private boolean inCH, lobbyReady, keyHeld, baseline;

    public void addListener(Listener l) { listeners.add(l); }

    public boolean inCrystalHollows() { return inCH; }
    /** True once we know whether the remembered data belongs to the lobby we are in. */
    public boolean lobbyReady() { return lobbyReady; }
    public Map<String, Vec3> crystalPositions() { return lobbyReady ? crystalPos : Map.of(); }

    /** Guardian base (feet) positions, one per guardian. */
    public List<Vec3> guardians() {
        List<Vec3> out = new ArrayList<>();
        for (Guard g : guards) out.add(g.pos);
        return out;
    }

    public void forgetCrystals() { crystalPos.clear(); lastPickup.clear(); }

    public void tick(Minecraft mc) {
        clock++;
        if (mc.player == null || mc.level == null) { lastLevel = null; inCH = false; lobbyReady = false; return; }
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            ticks = 0; baseline = false; keyHeld = false; lobbyReady = false;
            guards.clear();
            crystalChat.reset();
        }
        ticks++;

        Vec3 p = mc.player.position();
        inCH = onIsland() && p.x >= 200 && p.x <= 826 && p.z >= 200 && p.z <= 826 && p.y >= 25 && p.y <= 192;
        if (!inCH) return;

        if (!lobbyReady && ticks >= SETTLE_TICKS) {
            String id = serverId(mc);
            if (id != null || ticks >= ID_GIVE_UP_TICKS) enterLobby(id);
        }

        if (ticks % 10 == 0) scanGuards(mc);
        if (ticks % 4 == 0) scanInventory(mc, p);
    }

    /** The tab list's area, else Hypixel's location packet; when neither is known, leave it to the coordinates. */
    private static boolean onIsland() {
        String island = SkyBlockLocation.island();
        if (island.isEmpty()) island = HypixelLocation.currentMap();
        return island == null || island.isEmpty() || ISLAND.equalsIgnoreCase(island);
    }

    private static String serverId(Minecraft mc) {
        for (String line : Sidebar.lines(mc)) {
            Matcher m = SERVER_ID.matcher(line);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private void enterLobby(String id) {
        boolean same = id != null && id.equals(dataLobby);
        if (!same) {
            forgetCrystals();
            for (Listener l : listeners) l.onLobbyChange();
        }
        dataLobby = id;
        lobbyReady = true;
        if (debugCrystals()) SkyHubClient.LOGGER.info("[crystal hollows] lobby id {} ({})", id, same ? "same, kept data" : "new, cleared data");
    }

    /** One chat line with colour codes removed. */
    public void onChatLine(String line) {
        String crystal = crystalChat.feed(line);
        if (!inCH || !lobbyReady) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (crystal != null) {
            if (debugCrystals()) SkyHubClient.LOGGER.info("[crystal hollows] matched pickup of {} from chat line '{}'", crystal, line);
            collect(crystal, mc.player.position());
        }
        if (line.startsWith(DOOR_OPENING)) {
            if (debugGuards()) SkyHubClient.LOGGER.info("[crystal hollows] matched door opening line '{}'", line);
            for (Listener l : listeners) l.onKeyHandedIn();
        }
    }

    /** Chat and inventory can both report one pickup, so repeats within 30 seconds are ignored. */
    private void collect(String crystal, Vec3 pos) {
        Integer last = lastPickup.get(crystal);
        if (last != null && clock - last < SAME_PICKUP_TICKS) return;
        lastPickup.put(crystal, clock);
        crystalPos.putIfAbsent(crystal, pos); // first find per lobby wins
        for (Listener l : listeners) l.onCrystalCollected(crystal, pos);
    }

    /**
     * Guardians can be an NPC body plus separate name-tag armour stands, so sightings are merged by horizontal
     * distance and the NPC body's feet are preferred for the height.
     */
    private void scanGuards(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            String n = nameOf(e);
            if (n == null || !Text.strip(n).toLowerCase(Locale.ROOT).contains(GUARDIAN_NAME)) continue;
            Entity body = e instanceof ArmorStand ? bodyUnder(mc, e) : e;
            Vec3 pos;
            if (body != null) pos = body.position();
            else if (e instanceof ArmorStand a && a.isMarker()) pos = e.position().add(0, -2, 0); // tag floats above
            else pos = e.position();
            addGuard(pos, body != null);
        }
    }

    private void addGuard(Vec3 pos, boolean fromNpc) {
        for (Guard g : guards) {
            if (Math.hypot(g.pos.x - pos.x, g.pos.z - pos.z) < 1.5) {
                if (fromNpc && !g.fromNpc) { g.pos = pos; g.fromNpc = true; }
                return;
            }
        }
        guards.add(new Guard(pos, fromNpc));
        if (debugGuards()) SkyHubClient.LOGGER.info("[crystal hollows] matched guardian at {} (npc body: {})", pos, fromNpc);
    }

    private static Entity bodyUnder(Minecraft mc, Entity tag) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player || e instanceof ArmorStand || !(e instanceof LivingEntity)) continue;
            if (Math.hypot(e.getX() - tag.getX(), e.getZ() - tag.getZ()) < 0.6 && Math.abs(e.getY() - tag.getY()) < 3) return e;
        }
        return null;
    }

    /** The mob a name tag belongs to: the entity itself, or the one under a floating tag. Null if it is not there. */
    static Entity bodyOf(Minecraft mc, Entity tag) { return tag instanceof ArmorStand ? bodyUnder(mc, tag) : tag; }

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
        boolean key = isJungleKey(mc.player.containerMenu.getCarried()); // held on the cursor still counts
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            if (isJungleKey(st)) key = true;
            String n = Text.name(st);
            for (int c = 0; c < CRYSTALS.length; c++) {
                if (n.equalsIgnoreCase(CRYSTALS[c] + " Crystal")) counts[c] += st.getCount();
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

        // Only next to a guardian: dropping the key or storing it elsewhere must not count.
        if (lobbyReady && keyHeld && !key && mc.gui.screen() == null && nearGuardian(p)) {
            if (debugGuards()) SkyHubClient.LOGGER.info("[crystal hollows] Jungle Key left the inventory next to a guardian");
            for (Listener l : listeners) l.onKeyHandedIn();
        }
        keyHeld = key;

        for (int c = 0; c < CRYSTALS.length; c++) { // fallback in case the chat banner is missed
            if (lobbyReady && counts[c] > crystalCounts[c]) collect(CRYSTALS[c], p);
            crystalCounts[c] = counts[c];
        }
    }

    private static boolean isJungleKey(ItemStack st) {
        return !st.isEmpty() && Text.name(st).toLowerCase(Locale.ROOT).contains("jungle key");
    }

    public boolean nearGuardian(Vec3 p) {
        for (Guard g : guards) if (g.pos.distanceTo(p) <= KEY_HAND_IN_RANGE) return true;
        return false;
    }

    private static boolean debugCrystals() {
        return Features.CRYSTAL_PATH.debug.get() || Features.MOD_SETTINGS.debug.get();
    }

    private static boolean debugGuards() {
        return Features.JUNGLE_CHEESE.debug.get() || Features.MOD_SETTINGS.debug.get();
    }
}
