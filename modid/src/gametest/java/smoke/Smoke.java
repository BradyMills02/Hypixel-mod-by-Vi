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
            sp.getClientLevel().waitForChunksRender();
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
            c.getInput().pressKey(InputConstants.KEY_RSHIFT);
            c.waitTicks(10);
            c.runOnClient(m -> System.out.println("SMOKE rshift -> " + m.gui.screen()));
            c.takeScreenshot("s4-menu");
            c.runOnClient(m -> {
                try {
                    var cat = SkyHubScreen.class.getDeclaredField("selCategory"); cat.setAccessible(true);
                    var sub = SkyHubScreen.class.getDeclaredField("selSub"); sub.setAccessible(true);
                    var f = vi.modid.core.Features.COCOON_MARKER;
                    for (Category k : Category.values()) for (String n : k.subcategories())
                        if (n.contains("Diana")) { cat.set(null, k); sub.set(null, n); }
                    System.out.println("SMOKE tab " + cat.get(null) + " / " + sub.get(null));
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            c.waitTicks(5);
            c.takeScreenshot("s5-diana-settings");
            c.runOnClient(m -> m.setScreenAndShow(new HudEditorScreen()));
            c.waitTicks(10);
            c.takeScreenshot("s6-edit-hud");
            c.runOnClient(m -> m.setScreenAndShow(new PetWheelEditScreen(null, null)));
            c.waitTicks(10);
            c.takeScreenshot("s7-pet-wheel-edit");
            c.runOnClient(m -> vi.modid.client.gui.PetWheelScreen.open(null));
            c.waitTicks(10);
            c.takeScreenshot("s8-pet-wheel");
            c.runOnClient(m -> m.setScreenAndShow(null));
            c.waitTicks(100);
            c.takeScreenshot("s9-after-hatch");
        }
    }
}
