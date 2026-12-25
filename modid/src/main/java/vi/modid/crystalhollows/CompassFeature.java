package vi.modid.crystalhollows;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import vi.modid.client.Chat;
import vi.modid.client.SkyHubClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Features;
import vi.modid.core.Setting;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.TabList;
import vi.modid.skyblock.Text;

/**
 * Wishing Compass solver. You use the compass twice from two spots; its particle trails point at the target, and
 * where they cross is the place. It only watches: it never uses the compass or stops you from using it.
 */
public class CompassFeature extends Feature implements CrystalHollowsState.Listener {
    private static final String ITEM = "WISHING_COMPASS", KEY = "JUNGLE_KEY";
    private static final double EYES = 1.62, APART = 8, ARRIVED = 12;
    private static final long NO_TRAIL_MS = 3_000;
    /** The compass points at the crystal inside the Jungle Temple; its door is always here from that. */
    private static final Vec3 TEMPLE_DOOR = new Vec3(-57, 36, -21);

    public final Setting.Bool marker = add(new Setting.Bool("marker", "Show The Found Place In The World", true));
    public final Setting.Action reset = add(new Setting.Action("reset", "First Direction", "Forget", this::startOver));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Compass Uses (debug)", false));

    private final CrystalHollowsState state;
    private final HollowsPlaces places;
    private CompassLines.Trail trail;
    private long trailAt;
    private CompassLines.Ray first;
    private HollowsZone firstZone;
    private String foundName;
    private Vec3 found;

    public CompassFeature(CrystalHollowsState state, HollowsPlaces places) {
        super("wishing_compass", "Wishing Compass Solver",
                "Use a Wishing Compass in two spots and it works out where it points. The place goes on the map and the route.",
                Category.MINING);
        this.state = state;
        this.places = places;
        state.addListener(this);
        setEnabled(true);
        WorldRender.register(this::render);
    }

    void install() {
        // Last in line, so a use that another mod stopped is not counted.
        Identifier late = Identifier.fromNamespaceAndPath("modbyvi", "compass");
        UseItemCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, late);
        UseBlockCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, late);
        UseItemCallback.EVENT.register(late, (player, level, hand) -> {
            used(player, player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register(late, (player, level, hand, hit) -> {
            used(player, player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
    }

    private void startOver() {
        trail = null;
        first = null;
        Chat.say("Compass direction forgotten.");
    }

    private void used(Player player, ItemStack item) {
        Minecraft mc = Minecraft.getInstance();
        if (!isEnabled() || player != mc.player || !state.inCrystalHollows() || !ITEM.equals(Text.skyblockId(item))) return;
        if (trail != null) return; // one click can arrive twice, and holding the button repeats it
        Vec3 p = player.position();
        if (HollowsZone.at(p.x, p.y, p.z) == HollowsZone.NUCLEUS) {
            Chat.say("The compass can only be worked out outside the Crystal Nucleus.");
            return;
        }
        trail = new CompassLines.Trail(p.x, p.y + EYES, p.z);
        trailAt = System.currentTimeMillis();
        if (debug.get()) SkyHubClient.LOGGER.info("[compass] used at {}", p);
    }

    void onParticle(ParticleType<?> type, double x, double y, double z) {
        if (trail == null || type != ParticleTypes.HAPPY_VILLAGER || !trail.add(x, y, z)) return;
        CompassLines.Ray ray = trail.ray();
        trail = null;
        if (ray != null) use(ray);
    }

    void onChatLine(String line) {
        if (line.startsWith("The Wishing Compass can't seem to locate anything")) trail = null;
    }

    void tick() {
        if (trail == null || System.currentTimeMillis() - trailAt < NO_TRAIL_MS) return;
        if (debug.get()) SkyHubClient.LOGGER.info("[compass] trail ended early with {} particles", trail.count());
        if (state.inCrystalHollows() && trail.count() > 0)
            Chat.say("The compass trail was cut short. Stand still and use it again.");
        trail = null;
    }

    private void use(CompassLines.Ray ray) {
        HollowsZone zone = HollowsZone.at(ray.x(), ray.y() - EYES, ray.z());
        if (debug.get()) SkyHubClient.LOGGER.info("[compass] in {}: {}", zone, ray);
        CompassLines.Ray before = first;
        boolean sameZone = zone == firstZone;
        first = ray;
        firstZone = zone;
        if (before == null) {
            Chat.say("First direction saved. Walk at least " + (int) APART + " blocks to the side and use the compass again.");
            return;
        }
        if (!sameZone) {
            Chat.say("You changed area, so this counts as the first direction. Use the compass once more in " + zone.label + ".");
            return;
        }
        if (Math.sqrt(sq(before.x() - ray.x()) + sq(before.y() - ray.y()) + sq(before.z() - ray.z())) < APART) {
            Chat.say("Too close to the last spot. Walk at least " + (int) APART + " blocks to the side and use the compass again.");
            return;
        }
        double[] at = CompassLines.cross(before, ray);
        if (at == null) {
            Chat.say("The two directions do not meet. Walk further to the side and use the compass again.");
            return;
        }
        first = null;
        solved(zone, new Vec3(at[0], at[1], at[2]));
    }

    private void solved(HollowsZone zone, Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        String name = HollowsText.compassTarget(zone, places.holds(zone.crystal), hasKey(mc),
                Features.CRYSTAL_PATH.hasKingsScent() || TabList.lines(mc).stream().anyMatch(l -> l.contains("King's Scent")));
        if (!near(zone, at)) name = HollowsText.TARGET;
        if (name.equals(HollowsText.TEMPLE)) at = at.add(TEMPLE_DOOR);
        places.add(name, at, HollowsPlaces.Source.COMPASS);
        foundName = name;
        found = at;
        BlockPos b = BlockPos.containing(at);
        Chat.say("§a" + (name.equals(HollowsText.TARGET) ? "The compass points at" : name + (name.equals(HollowsText.TEMPLE) ? " door:" : ":"))
                + "§r " + b.getX() + " " + b.getY() + " " + b.getZ());
        if (debug.get()) SkyHubClient.LOGGER.info("[compass] solved: {} at {}", name, at);
    }

    /** A place belongs to the area you used the compass in, give or take what sticks out of it. */
    private static boolean near(HollowsZone zone, Vec3 at) {
        double cx = Math.max(HollowsZone.MIN, Math.min(HollowsZone.MAX, at.x)), cz = Math.max(HollowsZone.MIN, Math.min(HollowsZone.MAX, at.z));
        if (Math.abs(cx - at.x) > 20 || Math.abs(cz - at.z) > 20 || at.y < 20 || at.y > HollowsZone.TOP + 10) return false;
        if (zone == HollowsZone.MAGMA) return at.y < HollowsZone.HEAT + 20;
        double m = HollowsZone.MIDDLE, reach = 100;
        boolean west = zone == HollowsZone.JUNGLE || zone == HollowsZone.GOBLIN;
        boolean north = zone == HollowsZone.JUNGLE || zone == HollowsZone.MITHRIL;
        return (west ? at.x < m + reach : at.x > m - reach) && (north ? at.z < m + reach : at.z > m - reach);
    }

    private static boolean hasKey(Minecraft mc) {
        if (mc.player == null) return false;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (KEY.equals(Text.skyblockId(inv.getItem(i)))) return true;
        return false;
    }

    private static double sq(double v) { return v * v; }

    private void render(WorldRender.Frame f) {
        if (!isEnabled() || !marker.get() || found == null || !places.ready()) return;
        var player = Minecraft.getInstance().player;
        if (player != null && player.position().distanceTo(found) < ARRIVED) { found = null; return; }
        int color = HollowsText.PLACES.get(foundName).color();
        BlockPos b = BlockPos.containing(found);
        f.blockBox(b.getX(), b.getY(), b.getZ(), color, 3);
        HollowsClient.farLabel(f, foundName, found.add(0, 2, 0), color);
    }

    @Override public void onLobbyChange() { trail = null; first = null; found = null; }
}
