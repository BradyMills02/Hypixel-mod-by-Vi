package vi.modid.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vi.modid.render.WorldRender;
import vi.modid.skyblock.Text;
import vi.modid.waypoints.WaypointsFeature;
import vi.modid.waypoints.WaypointsFeature.TempWaypoint;
import vi.modid.waypoints.WaypointsFeature.Waypoint;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** /viwp commands, chat coordinates, and drawing the waypoints in the world. */
public final class WaypointsClient {
    /** "x: 12, y: 70, z: -5" (the usual share format) or "12 70 -5" / "12, 70, -5". */
    private static final Pattern COORDS = Pattern.compile(
            "(?i)(?:x:\\s*(-?\\d{1,7})\\s*,?\\s*y:\\s*(-?\\d{1,3})\\s*,?\\s*z:\\s*(-?\\d{1,7}))|(?:^|\\s)(-?\\d{1,7}),?\\s+(-?\\d{1,3}),?\\s+(-?\\d{1,7})(?:\\s|$)");
    private static final Pattern PARTY = Pattern.compile("^Party > (?:\\[[^\\]]+\\] )?(\\w{1,16})[^:]*: (.*)$");
    private static final Pattern ALL = Pattern.compile("^(?:\\[\\d+\\] )?(?:\\S+ )?(?:\\[[^\\]]+\\] )?(\\w{1,16})[^:]*: (.*)$");

    private static WaypointsFeature feature;

    private WaypointsClient() {}

    public static void register(WaypointsFeature f) {
        feature = f;
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay || !feature.isEnabled()) return;
            onChat(Text.strip(message.getString()));
        });
        WorldRender.register(WaypointsClient::draw);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommands.literal("viwp")
                        .executes(ctx -> { help(ctx.getSource()); return 1; })
                        .then(ClientCommands.literal("add")
                                .executes(ctx -> addHere(ctx, "Waypoint"))
                                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> addHere(ctx, StringArgumentType.getString(ctx, "name")))))
                        .then(ClientCommands.literal("addat")
                                .then(ClientCommands.argument("x", IntegerArgumentType.integer())
                                        .then(ClientCommands.argument("y", IntegerArgumentType.integer())
                                                .then(ClientCommands.argument("z", IntegerArgumentType.integer())
                                                        .executes(ctx -> addAt(ctx, "Waypoint"))
                                                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                                                .executes(ctx -> addAt(ctx, StringArgumentType.getString(ctx, "name"))))))))
                        .then(ClientCommands.literal("remove")
                                .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            Waypoint w = feature.remove(StringArgumentType.getString(ctx, "name"));
                                            Chat.say(w == null ? "§cNo waypoint called that here. /viwp list shows them." : "Removed §e" + w.name);
                                            return w == null ? 0 : 1;
                                        })))
                        .then(ClientCommands.literal("clear").executes(ctx -> {
                            feature.clear(WaypointsFeature.currentIsland());
                            Chat.say("Cleared every waypoint on " + WaypointsFeature.currentIsland() + ".");
                            int left = feature.here().size();
                            if (left > 0) Chat.say("§7" + left + " saved without an island still show everywhere. Use /viwp remove for those.");
                            return 1;
                        }))
                        .then(ClientCommands.literal("list").executes(ctx -> { list(); return 1; }))));
    }

    private static void help(FabricClientCommandSource src) {
        Chat.say("/viwp add <name>  §7- waypoint where you stand");
        Chat.say("/viwp addat <x> <y> <z> <name>  §7- waypoint at coordinates");
        Chat.say("/viwp list  |  /viwp remove <name or number>  |  /viwp clear");
    }

    private static int addHere(CommandContext<FabricClientCommandSource> ctx, String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        BlockPos p = mc.player.blockPosition();
        return add(name, p.getX(), p.getY(), p.getZ());
    }

    private static int addAt(CommandContext<FabricClientCommandSource> ctx, String name) {
        return add(name, IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"), IntegerArgumentType.getInteger(ctx, "z"));
    }

    private static int add(String name, int x, int y, int z) {
        if (!feature.isEnabled()) { Chat.say("§cTurn on Custom Waypoints first (Social > Waypoints)."); return 0; }
        String island = WaypointsFeature.currentIsland();
        feature.add(island, new Waypoint(name, x, y, z));
        Chat.say("Added §e" + name + "§r at " + x + ", " + y + ", " + z
                + (WaypointsFeature.UNKNOWN.equals(island) ? ". Not sure which island you're on, so it shows everywhere." : " on " + island + "."));
        return 1;
    }

    private static void list() {
        String island = WaypointsFeature.currentIsland();
        List<Waypoint> l = feature.here();
        int onIsland = feature.on(island).size();
        if (l.isEmpty()) { Chat.say("No waypoints on " + island + ". Other islands: " + feature.counts()); return; }
        Chat.say("Waypoints on " + island + ":");
        for (int i = 0; i < l.size(); i++) {
            Waypoint w = l.get(i);
            Chat.say((i + 1) + ". §e" + w.name + "§r  " + w.x + ", " + w.y + ", " + w.z + (i < onIsland ? "" : "  §7(no island, shows everywhere)"));
        }
    }

    private static void onChat(String s) {
        String who, body;
        Matcher pm = PARTY.matcher(s);
        if (pm.matches()) {
            if (!feature.fromParty.get()) return;
            who = pm.group(1); body = pm.group(2);
        } else {
            if (!feature.fromAll.get() || s.startsWith("Guild >") || s.startsWith("From ") || s.startsWith("To ")) return;
            Matcher am = ALL.matcher(s);
            if (!am.matches()) return;
            who = am.group(1); body = am.group(2);
        }
        int[] at = coords(body);
        if (at == null) return;
        int x = at[0], y = at[1], z = at[2];
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[waypoints] coords from {}: '{}' -> {} {} {}", who, s, x, y, z);
        feature.temp.removeIf(t -> t.name().equals(who));
        feature.temp.add(new TempWaypoint(who, x, y, z, System.currentTimeMillis() + (long) (feature.tempMinutes.get() * 60_000)));
        Chat.say("Waypoint from §e" + who + "§r at " + x + ", " + y + ", " + z + " (temporary).");
    }

    /** The first place named in a chat message, or null. */
    private static int[] coords(String body) {
        Matcher c = COORDS.matcher(body);
        while (c.find()) {
            boolean named = c.group(1) != null;
            int x = Integer.parseInt(c.group(named ? 1 : 4)), y = Integer.parseInt(c.group(named ? 2 : 5)), z = Integer.parseInt(c.group(named ? 3 : 6));
            if (y < -64 || y > 320) continue;
            if (named || isPlace(x, y, z, body.substring(0, c.start(4)), body.substring(c.end(6)))) return new int[]{x, y, z};
        }
        return null;
    }

    /** Whether three bare numbers are a place, and not a countdown or a list ("starting in 3 2 1 go"). */
    private static boolean isPlace(int x, int y, int z, String before, String after) {
        if (x < 0 || y < 0 || z < 0) return true;
        if (x - y == y - z) return false; // 3 2 1, 30 20 10
        if (x >= 100 || y >= 100 || z >= 100) return true;
        return y >= 10 && !before.matches(".*\\d,?\\s*") && !after.matches(",?\\s*\\d.*"); // 10 5 3, 60 30 10 5
    }

    private static void draw(WorldRender.Frame f) {
        if (feature == null || !feature.isEnabled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (mc.level != tempLevel) {
            if (tempLevel != null) feature.temp.clear();
            tempLevel = mc.level;
        }
        long now = System.currentTimeMillis();
        Vec3 me = mc.player.position();
        feature.temp.removeIf(t -> now > t.until() || me.distanceToSqr(t.x() + 0.5, t.y(), t.z() + 0.5) < 9);
        int color = feature.argb();
        for (Waypoint w : feature.here()) drawOne(f, me, w.name, w.x, w.y, w.z, color);
        for (TempWaypoint t : feature.temp) drawOne(f, me, t.name(), t.x(), t.y(), t.z(), 0xFFFFAA00);
    }

    private static Object tempLevel; // the world the temporary waypoints are in

    private static void drawOne(WorldRender.Frame f, Vec3 me, String name, int x, int y, int z, int color) {
        double dist = Math.sqrt(me.distanceToSqr(x + 0.5, y + 0.5, z + 0.5));
        if (dist > feature.maxDistance.get()) return;
        f.blockBox(x, y, z, color, 2f);
        if (feature.showBeam.get()) f.beam(x, y + 1, z, 80, color, 2f);
        String label = feature.showDistance.get() ? name + " " + String.format(Locale.ROOT, "(%.0fm)", dist) : name;
        // labels far away get bigger so they stay readable
        float scale = (float) Math.max(1.0, dist / 12.0);
        f.label(label, new Vec3(x + 0.5, y + 1.6, z + 0.5), scale, color);
    }
}
