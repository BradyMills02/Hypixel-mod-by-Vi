package vi.modid.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import vi.modid.render.WorldRender;
import vi.modid.routes.Route;
import vi.modid.routes.RoutesFeature;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** /viroute commands and drawing the active mining and foraging routes (hidden behind blocks, never see-through). */
public final class RoutesClient {
    private static final int NEXT_COLOR = 0xFFFFFFFF;

    private RoutesClient() {}

    public static void register(RoutesFeature... features) {
        for (RoutesFeature f : features) WorldRender.register(frame -> draw(f, frame.occluded()));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal("viroute")
                    .executes(ctx -> { Chat.say("Use §e/viroute mining§r or §e/viroute foraging§r."); return 1; });
            for (RoutesFeature f : features) root.then(commands(f));
            dispatcher.register(root);
        });
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> commands(RoutesFeature f) {
        return ClientCommands.literal(f.kind.id)
                .executes(ctx -> { help(f); return 1; })
                .then(ClientCommands.literal("import")
                        .executes(ctx -> { f.importFromClipboard(null); return 1; })
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> { f.importFromClipboard(StringArgumentType.getString(ctx, "name")); return 1; })))
                .then(ClientCommands.literal("export").executes(ctx -> { f.exportToClipboard(); return 1; }))
                .then(ClientCommands.literal("list").executes(ctx -> { list(f); return 1; }))
                .then(ClientCommands.literal("use")
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> use(f, StringArgumentType.getString(ctx, "name")))))
                .then(ClientCommands.literal("off").executes(ctx -> { f.select(null); Chat.say("Route hidden."); return 1; }))
                .then(ClientCommands.literal("delete")
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> { f.remove(StringArgumentType.getString(ctx, "name")); return 1; })))
                .then(ClientCommands.literal("new")
                        .executes(ctx -> newRoute(f, null))
                        .then(ClientCommands.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> newRoute(f, StringArgumentType.getString(ctx, "name")))))
                .then(ClientCommands.literal("add").executes(ctx -> addPoint(f)))
                .then(ClientCommands.literal("undo").executes(ctx -> undo(f)))
                .then(ClientCommands.literal("here").executes(ctx -> here(f)))
                .then(ClientCommands.literal("skip").executes(ctx -> step(f, 1)))
                .then(ClientCommands.literal("back").executes(ctx -> step(f, -1)))
                .then(ClientCommands.literal("restart").executes(ctx -> { f.next = 0; Chat.say("Route restarted."); return 1; }));
    }

    private static void help(RoutesFeature f) {
        String c = "/viroute " + f.kind.id;
        Chat.say(c + " import [name]  §7- route from your clipboard");
        Chat.say(c + " list | use <name> | off | delete <name> | export");
        Chat.say(c + " new [name], then " + c + " add  §7- record a route, one point where you stand (undo removes the last)");
        Chat.say(c + " skip | back | restart  §7- change which point is next");
        Chat.say(c + " here  §7- move the selected route to this island");
    }

    private static void list(RoutesFeature f) {
        if (f.routes().isEmpty()) { Chat.say("No " + f.kind.label.toLowerCase(Locale.ROOT) + " routes yet. Copy one and use /viroute " + f.kind.id + " import."); return; }
        Route a = f.activeRoute();
        Chat.say(f.kind.label + " routes:");
        for (Route r : f.routes())
            Chat.say((r == a ? "§a> " : "  ") + "§e" + r.name + "§r  " + r.points.size() + " points, " + r.island);
    }

    private static int use(RoutesFeature f, String name) {
        Route r = f.find(name);
        if (r == null) { Chat.say("§cNo route called that. /viroute " + f.kind.id + " list shows them."); return 0; }
        f.select(r);
        Chat.say("Following §e" + r.name + "§r." + (RoutesFeature.onIsland(r) ? "" : " It shows when you're on " + r.island + "."));
        if (!f.isEnabled()) Chat.say("§7" + f.name() + " is off. Turn it on in the menu (Right Shift).");
        return 1;
    }

    private static int newRoute(RoutesFeature f, String name) {
        Route r = f.create(name == null ? "My Route" : name);
        f.select(r);
        Chat.say("Made §e" + r.name + "§r on " + r.island + ". Stand on each spot and use /viroute " + f.kind.id + " add.");
        return 1;
    }

    private static int addPoint(RoutesFeature f) {
        Route r = f.activeRoute();
        Minecraft mc = Minecraft.getInstance();
        if (r == null) { Chat.say("§cSelect or make a route first (/viroute " + f.kind.id + " new)."); return 0; }
        if (mc.player == null) return 0;
        BlockPos p = mc.player.blockPosition();
        r.points.add(new Route.Point(p.getX(), p.getY(), p.getZ(), null));
        f.changed();
        Chat.say("Point " + r.points.size() + " at " + p.getX() + ", " + p.getY() + ", " + p.getZ() + ".");
        return 1;
    }

    private static int undo(RoutesFeature f) {
        Route r = f.activeRoute();
        if (r == null || r.points.isEmpty()) { Chat.say("§cNothing to undo."); return 0; }
        r.points.remove(r.points.size() - 1);
        f.changed();
        f.next = Math.min(f.next, Math.max(0, r.points.size() - 1));
        Chat.say("Removed the last point (" + r.points.size() + " left).");
        return 1;
    }

    private static int here(RoutesFeature f) {
        Route r = f.activeRoute();
        if (r == null) { Chat.say("§cSelect a route first."); return 0; }
        r.island = RoutesFeature.currentIsland();
        f.changed();
        Chat.say("§e" + r.name + "§r now shows on " + r.island + ".");
        return 1;
    }

    private static int step(RoutesFeature f, int by) {
        Route r = f.activeRoute();
        if (r == null || r.points.isEmpty()) { Chat.say("§cNo route selected."); return 0; }
        int n = r.points.size();
        f.next = ((f.next + by) % n + n) % n;
        Chat.say("Next point: " + (f.next + 1) + "/" + n + ".");
        return 1;
    }

    private static Vec3 centre(Route.Point p) { return new Vec3(p.x + 0.5, p.y + 0.5, p.z + 0.5); }

    private static void draw(RoutesFeature f, WorldRender.Frame frame) {
        if (!f.isEnabled()) return;
        Route r = f.activeRoute();
        Minecraft mc = Minecraft.getInstance();
        if (r == null || r.points.isEmpty() || mc.player == null || !RoutesFeature.onIsland(r)) return;
        List<Route.Point> pts = r.points;
        int n = pts.size();
        if (f.next >= n) f.next = 0;

        Vec3 me = mc.player.position();
        double reach = f.reach.get();
        Route.Point cur = pts.get(f.next);
        if (me.distanceToSqr(cur.x + 0.5, cur.y + 0.5, cur.z + 0.5) <= reach * reach) {
            if (f.next + 1 < n) f.next++;
            else if (f.loop.get()) f.next = 0;
            cur = pts.get(f.next);
        }

        int color = f.argb();
        float w = f.width.get().floatValue();
        double maxSq = f.maxDistance.get() * f.maxDistance.get();
        int ahead = (int) Math.round(f.ahead.get());
        boolean loop = f.loop.get();
        int count = ahead <= 0 ? n : Math.min(n, ahead + 1);

        // Visible part of the route, starting at the next point.
        List<Vec3> path = new ArrayList<>();
        for (int k = 0; k < count; k++) {
            int i = f.next + k;
            if (i >= n) { if (!loop) break; i -= n; }
            Route.Point p = pts.get(i);
            Vec3 c = centre(p);
            boolean near = me.distanceToSqr(c) <= maxSq;
            if (near) {
                path.add(c);
                frame.blockBox(p.x, p.y, p.z, i == f.next ? NEXT_COLOR : color, i == f.next ? w + 1 : w);
                if (f.numbers.get() || i == f.next) {
                    String label = p.label != null ? p.label : String.valueOf(i + 1);
                    if (i == f.next) label = label + String.format(Locale.ROOT, " (%.0fm)", Math.sqrt(me.distanceToSqr(c)));
                    float scale = (float) Math.max(1.0, Math.sqrt(me.distanceToSqr(c)) / 14.0);
                    frame.label(label, c.add(0, 1.0, 0), scale, i == f.next ? NEXT_COLOR : color);
                }
            } else if (path.size() >= 2) {
                frame.line(path, color, w);
                path = new ArrayList<>();
            } else {
                path.clear();
            }
        }
        // Close the loop when the whole route is shown.
        if (loop && ahead <= 0 && n > 2) {
            Vec3 start = centre(pts.get(f.next));
            if (me.distanceToSqr(start) <= maxSq && !path.isEmpty()) path.add(start);
        }
        if (path.size() >= 2) frame.line(path, color, w);

        if (f.tracer.get()) {
            Vec3 eye = mc.player.getEyePosition().add(mc.player.getLookAngle().scale(1.5)).add(0, -0.4, 0);
            frame.line(eye, centre(cur), NEXT_COLOR, Math.max(1f, w - 1));
        }
    }
}
