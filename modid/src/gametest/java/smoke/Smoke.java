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
        c.runOnClient(m -> {
            try {
                var f = vi.modid.core.Features.CRYSTAL_PATH;
                System.out.println("SMOKE fresh install: search=" + f.blockSearch.get() + " test=" + f.ignoreHeld.get());
                vi.modid.core.ConfigManager.save();
                var file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("skyhub.json");
                String old = java.nio.file.Files.readString(file);
                String was = old.replace("\"block_search\": false", "\"find_by_blocks\": true");
                System.out.println("SMOKE config edited=" + !was.equals(old));
                java.nio.file.Files.writeString(file, was);
                vi.modid.core.ConfigManager.load();
                System.out.println("SMOKE config saved as on by 0.11.3: search=" + f.blockSearch.get());
            } catch (Exception e) { throw new RuntimeException(e); }
        });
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
            c.runOnClient(m -> {
                for (var f : vi.modid.core.FeatureRegistry.all())
                    if (f instanceof vi.modid.diana.DianaTrackerFeature || f instanceof vi.modid.mining.MiningProfitFeature
                            || f instanceof vi.modid.slayer.SlayerLootFeature || f instanceof vi.modid.fishing.FishingFeature
                            || f instanceof vi.modid.foraging.ForagingFeature || f instanceof vi.modid.hunting.HuntingTrackerFeature)
                        f.setEnabled(true);
            });
            s.runCommand("tellraw @a \"Woah! You dug out a Minos Inquisitor!\"");
            s.runCommand("tellraw @a \"RARE DROP! You dug out a Griffin Feather!\"");
            c.waitTicks(40);
            c.takeScreenshot("t1-trackers");
            c.getInput().pressKey(InputConstants.KEY_E);
            c.waitTicks(20);
            c.takeScreenshot("t2-trackers-inventory");
            c.runOnClient(m -> m.player.closeContainer());
            String pet = "{Slot:%db,id:\"minecraft:%s\",count:1,components:{\"minecraft:custom_name\":\"%s\",\"minecraft:lore\":[\"%s Pet\",\"Left-click to summon!\"]}}";
            s.runCommand("setblock 0 -60 -3 minecraft:chest{CustomName:\"Pets\",Items:["
                    + pet.formatted(10, "honeycomb", "[Lvl 100] Bee", "Farming") + ","
                    + pet.formatted(11, "iron_ingot", "[Lvl 80] Scatha", "Mining") + "]}");
            c.waitTicks(5);
            openPets(sp); c.waitTicks(20);
            c.runOnClient(m -> m.player.closeContainer());
            c.waitTicks(5);
            c.runOnClient(m -> vi.modid.pets.PetWheelStore.wheels().get(0).pets.addAll(vi.modid.pets.PetWheelStore.pets().keySet()));
            c.getInput().pressKey(InputConstants.KEY_R);
            c.waitTicks(10);
            c.runOnClient(m -> System.out.println("SMOKE R -> " + m.gui.screen() + " pets=" + vi.modid.pets.PetWheelStore.pets().keySet()));
            c.takeScreenshot("t3-wheel");
            c.runOnClient(m -> vi.modid.client.PetWheelClient.choose(vi.modid.pets.PetWheelStore.pet("Scatha")));
            c.runOnClient(m -> m.setScreenAndShow(null));
            c.waitTicks(5);
            openPets(sp); c.waitTicks(40);
            c.runOnClient(m -> System.out.println("SMOKE after picking Scatha: slot11=" + m.player.containerMenu.slots.get(11).getItem()
                    + " cursor=" + m.player.containerMenu.getCarried()));
            c.takeScreenshot("t4-lit-not-clicked");
            c.runOnClient(m -> m.player.closeContainer());
            c.waitTicks(5);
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
            check(c, "only right one left", 1, 9.5);
        }
    }

    private static void openPets(TestSingleplayerContext sp) {
        sp.getServer().runOnServer(srv -> {
            var p = srv.getPlayerList().getPlayers().get(0);
            p.openMenu((net.minecraft.world.level.block.entity.ChestBlockEntity) p.level().getBlockEntity(new net.minecraft.core.BlockPos(0, -60, -3)));
        });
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
