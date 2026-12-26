package vi.modid.crystalhollows;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Features;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.TabList;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Every place known in this lobby, from all the ways there are to learn one: another player's coordinates in chat,
 * Skyblocker's own list when it is installed (which includes what other Skyblocker users in the lobby found), areas
 * you walked into, the Wishing Compass and NPCs that talked to you. The later one in that list wins. Shared by the
 * map, the compass and the route, and emptied for every new lobby. Works the same without Skyblocker.
 */
public final class HollowsPlaces implements CrystalHollowsState.Listener {
    /** Least to most trusted. */
    public enum Source { CHAT, SKYBLOCKER, AREA, COMPASS, NPC }

    public record Found(Vec3 pos, Source source) {}

    private final CrystalHollowsState state;
    private final Map<String, EnumMap<Source, Vec3>> own = new LinkedHashMap<>();
    private Map<String, Vec3> skyblocker = Map.of();
    private Map<String, Boolean> crystals = Map.of();
    private int ticks;

    public HollowsPlaces(CrystalHollowsState state) {
        this.state = state;
        state.addListener(this);
    }

    public void tick(Minecraft mc) {
        if (!ready() || mc.player == null || ++ticks % 10 != 0) return;
        skyblocker = SkyblockerBridge.read();
        for (String line : Sidebar.lines(mc)) {
            String place = HollowsText.sidebarPlace(line);
            if (place != null) add(place, mc.player.position(), Source.AREA);
        }
        if (ticks % 20 == 0) crystals = CrystalText.tabCrystals(TabList.lines(mc));
    }

    public boolean ready() { return state.inCrystalHollows() && state.lobbyReady(); }

    /** One chat line with colour codes removed. */
    public void onChatLine(String line) {
        Minecraft mc = Minecraft.getInstance();
        if (!ready() || mc.player == null) return;
        String npc = HollowsText.npcPlace(line);
        if (npc != null) {
            add(npc, mc.player.position(), Source.NPC); // they only talk to you up close
            return;
        }
        if (!Features.HOLLOWS_MAP.chatPlaces.get()) return;
        HollowsText.Shared s = HollowsText.shared(line);
        if (s != null) add(s.place(), new Vec3(s.x() + 0.5, s.y(), s.z() + 0.5), Source.CHAT);
    }

    /** Remembers a place. The compass and chat replace what they said before, the rest keep their first sighting. */
    void add(String place, Vec3 pos, Source source) {
        EnumMap<Source, Vec3> m = own.computeIfAbsent(place, k -> new EnumMap<>(Source.class));
        Vec3 old = m.get(source);
        if (old != null && source != Source.COMPASS && source != Source.CHAT) return;
        m.put(source, pos);
        if (Features.HOLLOWS_MAP.debug.get() && !pos.equals(old))
            SkyHubClient.LOGGER.info("[crystal hollows] {} at {} from {}", place, BlockPos.containing(pos).toShortString(), source);
    }

    /** Everything known, best source for each place. */
    public Map<String, Found> all() {
        Map<String, Found> out = new LinkedHashMap<>();
        for (String place : HollowsText.PLACES.keySet()) {
            Found best = null;
            EnumMap<Source, Vec3> m = own.get(place);
            for (Source s : Source.values()) {
                Vec3 p = s == Source.SKYBLOCKER ? skyblocker.get(place) : m == null ? null : m.get(s);
                if (p != null) best = new Found(p, s);
            }
            if (best != null) out.put(place, best);
        }
        return out;
    }

    /** The same as plain positions, for the route. */
    Map<String, Vec3> positions() {
        Map<String, Vec3> out = new LinkedHashMap<>();
        all().forEach((name, f) -> out.put(name, f.pos()));
        return out;
    }

    /** True only when the tab list says you have this crystal. */
    boolean holds(String crystal) { return crystal != null && Boolean.TRUE.equals(crystals.get(crystal)); }

    @Override public void onLobbyChange() {
        own.clear();
        skyblocker = Map.of();
        crystals = Map.of();
    }
}
