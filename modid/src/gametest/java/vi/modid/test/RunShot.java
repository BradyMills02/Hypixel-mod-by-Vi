package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;
import com.google.gson.JsonParser;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.*;
import vi.modid.crystalhollows.*;
import java.util.*;
public class RunShot implements FabricClientGameTest {
    static Object get(Object o, Class<?> k, String f) { try { var x = k.getDeclaredField(f); x.setAccessible(true); return x.get(o); } catch (Exception e) { throw new RuntimeException(e); } }
    static void set(Class<?> k, String f, Object v) { try { var x = k.getDeclaredField(f); x.setAccessible(true); x.set(null, v); } catch (Exception e) { throw new RuntimeException(e); } }
    static void say(String m) { System.out.println("RUNCHECK " + m); }
    static CrystalPathFeature r() { return Features.CRYSTAL_PATH; }
    static String plan() { return "run=" + get(r(), CrystalPathFeature.class, "run") + " lead=" + get(r(), CrystalPathFeature.class, "plan") + " walkline=" + (get(r(), CrystalPathFeature.class, "path") != null); }
    static void call(String m) { try { var x = CrystalPathFeature.class.getDeclaredMethod(m); x.setAccessible(true); x.invoke(r()); } catch (Exception e) { throw new RuntimeException(e); } }
    @Override public void runTest(ClientGameTestContext c) {
        try (var w = c.worldBuilder().create()) {
            c.runOnClient(mc -> { mc.options.guiScale().set(1); mc.options.fov().set(90);
                say("defaults walk=" + r().walkable.get() + " lines=" + r().runLines.get() + " order=" + r().runOrder.get());
                say("ids " + r().settings().stream().map(Setting::id).toList()); });
            w.getServer().runCommand("time set noon");
            w.getServer().runCommand("gamemode spectator @a");
            c.waitTicks(5); w.getServer().runCommand("forceload add 505 505 521 521"); w.getServer().runCommand("fill 505 108 505 521 108 521 glass");
            w.getServer().runCommand("tp @a 513.5 109 513.5 -90 5");
            c.waitTicks(260); // the lobby id gives up after 200
            c.runOnClient(mc -> { say("in hollows " + Features.CH_STATE.inCrystalHollows() + " ready " + Features.CH_STATE.lobbyReady());
                var chat = new String[]{"[MVP+] Bob: Jungle Temple 330 100 340", "[MVP+] Bob: Mines of Divan 690 110 300", "[MVP+] Bob: Lost Precursor City 640 100 600",
                    "[MVP+] Bob: Goblin Queen's Den 300 110 700"};
                try { HollowsPlaces p = (HollowsPlaces) get(r(), CrystalPathFeature.class, "places"); for (String s : chat) p.onChatLine(s); say("places " + p.all()); } catch (Exception e) { throw new RuntimeException(e); } });
            c.waitTicks(15);
            c.runOnClient(mc -> say("no king: " + plan() + " queenWaits=" + get(r(), CrystalPathFeature.class, "queenWaits")));
            c.runOnClient(mc -> ((HollowsPlaces) get(r(), CrystalPathFeature.class, "places")).onChatLine("[MVP+] Bob: King Yolkar 400 110 640"));
            c.waitTicks(15);
            c.runOnClient(mc -> { say("king: " + plan()); call("compareOrders"); });
            c.takeScreenshot("run-nucleus");
            w.getServer().runCommand("tp @a 520 185 330 0 35"); c.waitTicks(60); c.takeScreenshot("run-above");
            c.runOnClient(mc -> { r().runOrder.set("Closest First"); }); c.waitTicks(15);
            c.runOnClient(mc -> { say("closest: " + plan()); r().runOrder.set("Shortest Run"); });
            w.getServer().runCommand("tp @a 640 101 600 90 0"); c.waitTicks(20);
            c.runOnClient(mc -> { try { var x = CrystalHollowsState.class.getDeclaredMethod("collect", String.class, Vec3.class); x.setAccessible(true); x.invoke(Features.CH_STATE, "Sapphire", mc.player.position()); } catch (Exception e) { throw new RuntimeException(e); } }); c.waitTicks(15);
            c.runOnClient(mc -> { say("after city pickup: " + plan() + " hint=" + r().warpText()); });
            c.runOnClient(mc -> { r().onChatLine("[NPC] King Yolkar: You can sneak past them before the stench goes away"); }); c.waitTicks(15); c.runOnClient(mc -> say("king done: " + plan()));
            c.runOnClient(mc -> { r().walkable.set(true); }); c.waitTicks(30);
            c.runOnClient(mc -> { say("walking on: " + plan()); r().walkable.set(false); }); c.waitTicks(5);
            c.runOnClient(mc -> { say("walking off: " + plan());
                r().walkable.fromJson(JsonParser.parseString("false"));
                set(SkyHubScreen.class, "selCategory", Category.MINING); set(SkyHubScreen.class, "query", "crystal path"); @SuppressWarnings("unchecked") Set<String> x = (Set<String>) get(null, SkyHubScreen.class, "expanded"); x.add("crystal_path"); mc.options.guiScale().set(2); });
            c.setScreen(SkyHubScreen::new); c.waitTicks(5); c.takeScreenshot("run-menu");
            c.setScreen(() -> null);
        }
    }
}
