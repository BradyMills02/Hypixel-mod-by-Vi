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
            c.runOnClient(m -> {
                vi.modid.client.ItemSearchClient.LIST.add("ENCHANTED_COAL", "Enchanted Coal", 64);
                vi.modid.client.ItemSearchClient.LIST.add("minecraft:dirt", "Dirt", 5);
            });
            c.waitTicks(100);
            c.getInput().pressKey(InputConstants.KEY_E); c.waitTicks(20);
            c.takeScreenshot("n1-shopping");
            c.runOnClient(m -> m.player.closeContainer()); c.waitTicks(5);
            c.runOnClient(m -> m.setScreenAndShow(new vi.modid.client.gui.ItemSearchScreen())); c.waitTicks(10);
            c.takeScreenshot("n2-search");
            c.runOnClient(m -> m.setScreenAndShow(null));
            for (double t : new double[]{0, 5}) { c.runOnClient(m -> vi.modid.core.Features.MOD_SETTINGS.bazaarTax.set(t)); c.waitTicks(60); c.runOnClient(m -> {
                System.out.println("SMOKE profit rows at tax " + t + ": " + vi.modid.client.ProfitSummaryClient.rows("Session"));
            }); }
            c.runOnClient(m -> vi.modid.client.gui.ProfitSummaryScreen.open()); c.waitTicks(10);
            c.takeScreenshot("n3-profit");
            c.runOnClient(m -> m.setScreenAndShow(null)); c.waitTicks(5);
            // the Pets menu, two pages, behaving like a server menu: nothing moves, clicks are counted
            pets(sp, 1); c.waitTicks(20); pets(sp, 2); c.waitTicks(20);
            c.runOnClient(m -> m.player.closeContainer()); c.waitTicks(10);
            c.runOnClient(m -> {
                var l = vi.modid.pets.PetWheelStore.wheels().get(0).pets; l.clear();
                for (String n : new String[]{"Bee", "Scatha"})
                    for (var e : vi.modid.pets.PetWheelStore.pets().entrySet()) if (e.getValue().name.equals(n)) l.add(e.getKey());
                System.out.println("SMOKE wheel=" + l + " equip default=" + vi.modid.core.Features.PET_WHEEL.equipFromWheel.get());
            });
            CLICKS.clear();
            // default mode: picking never clicks
            c.getInput().pressKey(InputConstants.KEY_R); c.waitTicks(10);
            c.takeScreenshot("w0-default-wheel");
            slice(c, 1, 1); c.waitTicks(3); pets(sp, 1); c.waitTicks(20);
            clicks("default mode", "[]"); c.takeScreenshot("w1-default-lit");
            c.runOnClient(m -> m.player.closeContainer()); c.waitTicks(10);
            c.runOnClient(m -> vi.modid.core.Features.PET_WHEEL.equipFromWheel.set(true));
            // pet on this page
            c.getInput().pressKey(InputConstants.KEY_R); c.waitTicks(3); pets(sp, 1); c.waitTicks(20);
            c.takeScreenshot("w2-over-menu");
            slice(c, 0, 3); c.waitTicks(20);
            clicks("pet on page, 3 fast clicks", "[Bee]"); CLICKS.clear();
            c.waitTicks(40);
            // pet on the next page
            c.getInput().pressKey(InputConstants.KEY_R); c.waitTicks(3); pets(sp, 1); c.waitTicks(20);
            slice(c, 1, 3); c.waitTicks(5);
            clicks("other page, 3 fast clicks", "[Next Page]");
            pets(sp, 2); c.waitTicks(1); slice(c, 1, 1); c.waitTicks(20);
            clicks("click while page loads", "[Next Page]");
            c.takeScreenshot("w3-click-again");
            c.waitTicks(60);
            clicks("left alone, never clicks itself", "[Next Page]");
            slice(c, 1, 2); c.waitTicks(20);
            clicks("second click", "[Next Page, Scatha]");
            c.waitTicks(40);
            c.takeScreenshot("w4-after");
            c.runOnClient(m -> System.out.println("SMOKE screen after=" + m.gui.screen()));
            c.runOnClient(m -> { if (m.gui.screen() != null) m.player.closeContainer(); });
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
            parts(c, "before", null);
            s.runCommand("particle minecraft:angry_villager 8 -59 8 0 0 0 0 1 force"); c.waitTicks(3);
            parts(c, "far from the lynxes: shown", true); c.waitTicks(40);
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(3);
            check(c, "right", 1, 1.5); parts(c, "right lynx: hidden", false); c.takeScreenshot("l2-right-hidden");
            c.waitTicks(40);
            s.runCommand("particle minecraft:angry_villager -1.4 -59.2 5.1 0.2 0.2 0.2 0 3 force"); c.waitTicks(3);
            check(c, "left after swap", 1, -1.5); parts(c, "left lynx: hidden", false); c.takeScreenshot("l3-left-hidden");
            c.waitTicks(40);
            c.runOnClient(m -> vi.modid.core.Features.DIANA_HIGHLIGHT.hideLynxParticles.set(false));
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(3);
            check(c, "right, hiding off", 1, 1.5); parts(c, "hiding off: shown", true); c.takeScreenshot("l4-shown");
            c.waitTicks(40);
            c.runOnClient(m -> { vi.modid.core.Features.DIANA_HIGHLIGHT.hideLynxParticles.set(true); vi.modid.core.Features.DIANA_HIGHLIGHT.setEnabled(false); });
            c.waitTicks(3);
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(3);
            parts(c, "highlight off: shown", true);
            s.runCommand("tellraw @a \"Uh oh! You dug out Siamese Lynxes!\""); c.waitTicks(5);
            c.runOnClient(m -> vi.modid.core.Features.DIANA_HIGHLIGHT.setEnabled(true)); c.waitTicks(40);
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(3);
            parts(c, "on again: hidden", false); c.waitTicks(40);
            c.runOnClient(m -> vi.modid.core.Features.MOD_SETTINGS.showParticles.set(true));
            s.runCommand("particle minecraft:angry_villager 1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(3);
            check(c, "right, dev switch on", 1, 1.5); parts(c, "dev switch on: shown", true); c.takeScreenshot("l5-dev-switch");
            c.runOnClient(m -> { var sc = new SkyHubScreen(); m.setScreenAndShow(sc); }); c.waitTicks(5);
            c.runOnClient(m -> { for (var f : vi.modid.core.FeatureRegistry.all()) for (var x : f.settings()) if (x.isDev() && x.id().contains("particles")) System.out.println("SMOKE dev setting: " + f.name() + " / " + x.name()); m.setScreenAndShow(null); });
            c.waitTicks(40);
            s.runCommand("particle minecraft:angry_villager -1.5 -59 5 0 0 0 0 1 force"); c.waitTicks(5);
            s.runCommand("tp @e[tag=R] 9 -60 9"); s.runCommand("tp @e[tag=RT] 9 -58.8 9");
            c.waitTicks(10);
            check(c, "left, twin far away", 1, -1.5);
            s.runCommand("kill @e[tag=L]"); s.runCommand("kill @e[tag=LT]");
            c.waitTicks(30);
            check(c, "only right one left", 1, 9.5);
        }
    }

    static final java.util.List<String> CLICKS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private static void clicks(String what, String want) {
        System.out.println("SMOKE wheel [" + what + "] " + (CLICKS.toString().equals(want) ? "PASS " : "WRONG ") + CLICKS);
    }

    /** Really clicks the wheel's slice with the mouse, n times. */
    private static void slice(ClientGameTestContext c, int slice, int n) {
        double[] at = c.computeOnClient(m -> {
            int w = m.getWindow().getGuiScaledWidth(), h = m.getWindow().getGuiScaledHeight();
            double a = (slice + 0.5) * Math.PI / 3;
            return new double[]{(w / 2 + Math.sin(a) * 60) * m.getWindow().getGuiScale(), (h / 2 - Math.cos(a) * 60) * m.getWindow().getGuiScale()};
        });
        c.getInput().setCursorPos(at[0], at[1]);
        for (int i = 0; i < n; i++) c.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
    }

    private static net.minecraft.world.item.ItemStack item(net.minecraft.world.item.Item i, String name, String... lore) {
        var s = new net.minecraft.world.item.ItemStack(i);
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(name));
        s.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(
                java.util.Arrays.stream(lore).<net.minecraft.network.chat.Component>map(net.minecraft.network.chat.Component::literal).toList()));
        return s;
    }

    private static void pets(TestSingleplayerContext sp, int page) {
        sp.getServer().runOnServer(srv -> {
            var p = srv.getPlayerList().getPlayers().get(0);
            var box = new net.minecraft.world.SimpleContainer(54);
            if (page == 1) {
                box.setItem(10, item(net.minecraft.world.item.Items.HONEYCOMB, "[Lvl 100] Bee", "Farming Pet", "Left-click to summon!"));
                box.setItem(53, item(net.minecraft.world.item.Items.ARROW, "Next Page"));
            } else {
                box.setItem(12, item(net.minecraft.world.item.Items.IRON_INGOT, "[Lvl 80] Scatha", "Mining Pet", "Left-click to summon!"));
                box.setItem(45, item(net.minecraft.world.item.Items.ARROW, "Previous Page"));
            }
            p.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inv, pl) ->
                    new net.minecraft.world.inventory.ChestMenu(net.minecraft.world.inventory.MenuType.GENERIC_9x6, id, inv, box, 6) {
                        @Override
                        public void clicked(int slot, int button, net.minecraft.world.inventory.ContainerInput in, net.minecraft.world.entity.player.Player who) {
                            String n = slot < 0 ? "outside" : slots.get(slot).getItem().getHoverName().getString().replaceAll("\\[.*] ", "");
                            CLICKS.add(n);
                            if (n.equals("Bee") || n.equals("Scatha")) srv.execute(((net.minecraft.server.level.ServerPlayer) who)::closeContainer);
                        }
                    }, net.minecraft.network.chat.Component.literal("Pets (" + page + "/2)")));
        });
    }

    private static void parts(ClientGameTestContext c, String what, Boolean shown) {
        String n = c.computeOnClient(m -> m.particleEngine.countParticles());
        System.out.println("SMOKE particles [" + what + "] " + (shown == null ? "" : shown == !n.matches("[^1-9]*") ? "PASS " : "WRONG ") + n);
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
