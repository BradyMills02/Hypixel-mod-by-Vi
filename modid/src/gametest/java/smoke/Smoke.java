package smoke;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import com.mojang.blaze3d.platform.InputConstants;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.client.gui.PetWheelEditScreen;
import vi.modid.core.Category;
import vi.modid.hud.HudEditorScreen;

public class Smoke implements FabricClientGameTest {
    public void runTest(ClientGameTestContext c) {
        c.waitTicks(40);
        c.takeScreenshot("s1-first-screen");
        try (TestSingleplayerContext sp = c.worldBuilder().create()) {
            c.waitTicks(60);
            var s = sp.getServer();
            c.runOnClient(m -> {
                System.out.println("SMOKE player=" + m.player.getName().getString());
                vi.modid.core.Features.DIANA_HIGHLIGHT.debug.set(true);
                vi.modid.core.Features.COCOON_MARKER.debug.set(true);
            });
            String me = c.computeOnClient(m -> m.player.getName().getString());
            s.runCommand("time set noon");
            s.runCommand("tp @a ~ ~ ~ 0 5");
            c.waitTicks(10);
            s.runCommand("tellraw @a \"Woah! You dug out a Minos Inquisitor!\"");
            String at = "execute at @p run summon ";
            s.runCommand(at + "minecraft:armor_stand ~1 ~2.1 ~5 {Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"[Lv750] Minos Inquisitor 40M/40M❤\"}");
            s.runCommand(at + "minecraft:armor_stand ~1 ~1.8 ~5 {Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"Spawned by: " + me + "\"}");
            s.runCommand(at + "minecraft:zombie ~1 ~ ~5 {NoAI:1b,Silent:1b,PersistenceRequired:1b}");
            c.waitTicks(20);
            c.takeScreenshot("s2-highlight");
            s.runCommand("tellraw @a \"CAUGHT! You cocooned a Empyrean Harpy!\"");
            c.waitTicks(20);
            c.takeScreenshot("s3-cocoon");
            s.runCommand("kill @e[type=!player]");
            c.waitTicks(30);
            s.runCommand("time set noon");
            String cat = "{NoAI:1b,Silent:1b,PersistenceRequired:1b,Invulnerable:1b,Tags:[%s]}";
            s.runCommand("summon minecraft:ocelot -1.5 -60 5 " + cat.formatted("L"));
            s.runCommand("summon minecraft:ocelot 1.5 -60 5 " + cat.formatted("R"));
            String tag = "{Invisible:1b,NoGravity:1b,Marker:1b,CustomNameVisible:1b,CustomName:\"%s\",Tags:[%s]}";
            s.runCommand("summon minecraft:armor_stand -1.5 -58.8 5 " + tag.formatted("[Lv193] Bagheera 1.2M/1.2M\u2764", "LT"));
            s.runCommand("summon minecraft:armor_stand 1.5 -58.8 5 " + tag.formatted("[Lv193] Azrael 1.2M/1.2M\u2764", "RT"));
            s.runCommand("tellraw @a \"Uh oh! You dug out Siamese Lynxes!\"");
            c.waitTicks(20);
            check(c, "both before particles", 2, null); c.takeScreenshot("l1-both");
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force");
            c.waitTicks(5);
            check(c, "right", 1, 1.5); c.takeScreenshot("l2-right");
            s.runCommand("particle minecraft:angry_villager -1.4 -59.2 5.1 0.2 0.2 0.2 0 3 force");
            c.waitTicks(5);
            check(c, "left", 1, -1.5); c.takeScreenshot("l3-left");
            s.runCommand("tp @e[tag=R] 9 -60 9"); s.runCommand("tp @e[tag=RT] 9 -58.8 9");
            c.waitTicks(10);
            check(c, "left, twin far away", 1, -1.5);
            s.runCommand("kill @e[tag=L]"); s.runCommand("kill @e[tag=LT]");
            c.waitTicks(30);
            check(c, "only right one left", 1, 9.0);
        }
    }

    private static void check(ClientGameTestContext c, String what, int count, Double x) {
        String got = c.computeOnClient(m -> {
            var out = new java.util.ArrayList<String>();
            for (var e : m.level.entitiesForRendering())
                if (vi.modid.client.DianaHighlightClient.glowColour(e) != null) out.add(e.getType() + "@" + e.getX());
            boolean ok = out.size() == count && (x == null || out.get(0).endsWith("@" + x));
            return (ok ? "PASS " : "WRONG ") + out;
        });
        System.out.println("SMOKE lynx [" + what + "] " + got);
    }
}
