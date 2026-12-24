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
            c.runOnClient(m -> m.setScreenAndShow(new HudEditorScreen()));
            c.waitTicks(10);
            c.takeScreenshot("s6-edit-hud");
            c.runOnClient(m -> m.setScreenAndShow(null));
            c.getInput().pressKey(InputConstants.KEY_E);
            c.waitTicks(10);
            c.takeScreenshot("s3b-inventory");
            c.runOnClient(m -> m.player.closeContainer());
            String pet = "{Slot:%db,id:\"minecraft:%s\",count:1,components:{\"minecraft:custom_name\":\"%s\",\"minecraft:lore\":[\"%s Pet\",\"Left-click to summon!\"]}}";
            s.runCommand("setblock 0 -60 -3 minecraft:chest{CustomName:\"Pets\",Items:["
                    + pet.formatted(10, "honeycomb", "[Lvl 100] Bee", "Farming") + ","
                    + pet.formatted(11, "iron_ingot", "[Lvl 80] Scatha", "Mining") + ","
                    + pet.formatted(12, "feather", "\u2b50 [Lvl 90] Griffin", "Combat") + "]}");
            c.waitTicks(5);
            s.runOnServer(srv -> {
                var p = srv.getPlayerList().getPlayers().get(0);
                p.openMenu((net.minecraft.world.level.block.entity.ChestBlockEntity) p.level().getBlockEntity(new net.minecraft.core.BlockPos(0, -60, -3)));
            });
            c.waitTicks(20);
            c.takeScreenshot("s4-pets-menu");
            c.runOnClient(m -> m.player.closeContainer());
            c.waitTicks(5);
            c.runOnClient(m -> {
                var e = new PetWheelEditScreen(null, null);
                try { var f = PetWheelEditScreen.class.getDeclaredField("adding"); f.setAccessible(true);
                    m.setScreenAndShow(e); f.set(e, true); } catch (Exception x) { throw new RuntimeException(x); }
            });
            c.waitTicks(10);
            c.takeScreenshot("s7-add-pet");
            c.getInput().typeChars("sca");
            c.waitTicks(5);
            c.takeScreenshot("s7b-add-pet-search");
            c.runOnClient(m -> m.setScreenAndShow(null));
            c.waitTicks(5);
            c.getInput().pressKey(InputConstants.KEY_R);
            c.waitTicks(10);
            c.runOnClient(m -> System.out.println("SMOKE R -> " + m.gui.screen() + " equipFromWheel=" + vi.modid.core.Features.PET_WHEEL.equipFromWheel.get()));
            c.takeScreenshot("s8-pet-wheel");
            c.runOnClient(m -> m.setScreenAndShow(null));
            c.waitTicks(100);
            c.takeScreenshot("s9-after-hatch");
        }
    }
}
