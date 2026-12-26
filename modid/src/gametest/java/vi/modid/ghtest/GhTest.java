package vi.modid.ghtest;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import vi.modid.client.GreenhouseClient;
import vi.modid.greenhouse.*;
import java.util.List;

public class GhTest implements FabricClientGameTest {
    private static void click(ClientGameTestContext ctx, double gx, double gy, int button) {
        double s = ctx.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos(gx * s, gy * s);
        ctx.waitTicks(2);
        ctx.getInput().pressMouse(button);
        ctx.waitTicks(2);
    }
    @Override public void runTest(ClientGameTestContext ctx) {
        ctx.getInput().resizeWindow(1920, 1080);
        ctx.runOnClient(mc -> { mc.options.guiScale().set(4); mc.resizeGui(); });
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            var srv = sp.getServer();
            srv.runCommand("time set noon");
            srv.runCommand("fill -12 60 -12 12 73 12 minecraft:grass_block");
            srv.runCommand("fill -12 74 -12 12 90 12 minecraft:air");
            srv.runCommand("fill -5 73 -5 4 73 4 minecraft:farmland[moisture=7]");
            srv.runCommand("tp @a 0.5 80 9.5 180 45");
            srv.runCommand("gamemode creative @a");
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> { mc.player.getAbilities().flying = true; mc.player.onUpdateAbilities(); GreenhouseClient.DATA.plots().add(12);
                Suggestions.want(GreenhouseData.allOpen()); GreenhouseClient.DATA.add(Suggestions.get("chocoberry").copy()); });
            // half of the plan in the world, one wrong plant, one wrong ground, one grown spot
            int i = 0;
            for (Layout.Piece p : ctx.computeOnClient(mc -> List.copyOf(GreenhouseClient.DATA.current().pieces))) {
                i++;
                int x = p.x - 5, z = p.z - 5;
                if (p.grows) { if (i % 3 == 0) stand(srv, x, z, "chocoberry"); continue; }
                if (z >= 0) { if (i % 9 == 0) srv.runCommand("setblock " + x + " 73 " + z + " minecraft:soul_sand"); continue; }
                if (i % 11 == 0) srv.runCommand("setblock " + x + " 74 " + z + " minecraft:potatoes[age=7]");
                else stand(srv, x, z, p.id.equals("choconut") ? "Choconut" : p.id);
            }
            ctx.waitTicks(40);
            ctx.takeScreenshot("a_guide");
            srv.runCommand("tp @a 0.5 75 7.5 180 20");
            ctx.waitTicks(30);
            ctx.takeScreenshot("b_guide_close");
            srv.runCommand("fill -5 74 6 5 77 6 minecraft:stone");
            ctx.waitTicks(20);
            ctx.takeScreenshot("c_behind_wall");
            srv.runCommand("fill -5 74 6 5 77 6 minecraft:air");
            // the diagnostics menu, twice, two hours apart in what it says
            for (String next : new String[]{"1h 10m 5s", "2h 50m 5s"}) {
                ctx.runOnClient(mc -> {
                    ChestMenu m = ChestMenu.sixRows(5, mc.player.getInventory());
                    m.getSlot(4).set(item("Choconut", "A mutation"));
                    m.getSlot(20).set(item("Growth", "Stage: 2/8", "Times Mutated: 3", "", "Next Stage: " + next));
                    m.getSlot(21).set(item("Water", "Water: -30/100", "Lasts for: 5h 44m 59s"));
                    m.getSlot(24).set(item("Status", "Status: Growing"));
                    mc.setScreenAndShow(new ContainerScreen(m, mc.player.getInventory(), Component.literal("Crop Diagnostics")));
                });
                ctx.waitTicks(15);
                ctx.runOnClient(mc -> mc.setScreenAndShow(null));
                ctx.waitTicks(5);
            }
            System.out.println("GHTEST clock " + ctx.computeOnClient(mc -> GreenhouseClient.DATA.clock().cycle + " readings " + GreenhouseClient.DATA.readings().size()));
            ctx.runOnClient(mc -> vi.modid.core.Features.GREENHOUSE_PANEL.everywhere.set(true));
            ctx.waitTicks(25);
            ctx.takeScreenshot("d_panel");
            ctx.runOnClient(mc -> GreenhouseClient.openScreen());
            ctx.waitTicks(100);
            ctx.takeScreenshot("e_plan");
            // 480x270: panel 468x258 at 6,6; grid starts at 14+114+6=134, 34
            click(ctx, 134 + 30, 34 + 50, InputConstants.MOUSE_BUTTON_RIGHT);
            ctx.takeScreenshot("f_plan_hover");
            click(ctx, 14 + 72 + 80, 18, InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(80);
            ctx.takeScreenshot("g_grow");
            click(ctx, 80, 80, InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(20);
            ctx.takeScreenshot("h_picked");
            click(ctx, 14 + 72 + 160, 18, InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(40);
            ctx.takeScreenshot("i_shop");
            // a new layout by hand with only some slots
            ctx.runOnClient(mc -> { GreenhouseClient.DATA.addEmpty(); for (int k = 0; k < 100; k++) GreenhouseClient.DATA.open()[k] = k / 10 >= 3 && k / 10 < 7 && k % 10 > 2 && k % 10 < 6; });
            click(ctx, 14 + 72 + 30, 18, InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(60);
            ctx.takeScreenshot("j_slots"); click(ctx, 330, 251, InputConstants.MOUSE_BUTTON_LEFT); ctx.takeScreenshot("j2_myslots"); click(ctx, 14 + 9 + 18*4, 34 + 9 + 18*8, InputConstants.MOUSE_BUTTON_LEFT); click(ctx, 134 + 3*20 + 10, 34 + 3*20 + 10, InputConstants.MOUSE_BUTTON_LEFT); click(ctx, 14 + 9, 34 + 9, InputConstants.MOUSE_BUTTON_LEFT); click(ctx, 134 + 5*20 + 10, 34 + 5*20 + 10, InputConstants.MOUSE_BUTTON_LEFT); ctx.takeScreenshot("j3_big");
            ctx.runOnClient(mc -> { mc.options.guiScale().set(3); mc.resizeGui(); });
            click(ctx, 60 + 8 + 72 + 80, 27, InputConstants.MOUSE_BUTTON_LEFT);
            ctx.waitTicks(80);
            ctx.takeScreenshot("k_grow_small");
            ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        }
    }
    private static ItemStack item(String name, String... lore) {
        ItemStack s = new ItemStack(Items.PAPER);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        s.set(DataComponents.LORE, new ItemLore(java.util.Arrays.stream(lore).map(l -> (Component) Component.literal(l)).toList()));
        return s;
    }
    private static void stand(net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext srv, int x, int z, String name) {
        srv.runCommand("summon minecraft:armor_stand " + (x + 0.5) + " 73 " + (z + 0.5) + " {NoGravity:1b,Invisible:1b,equipment:{head:{id:\"minecraft:player_head\",count:1,components:{\"minecraft:custom_name\":\"" + name + "\"}}}}");
    }
}
