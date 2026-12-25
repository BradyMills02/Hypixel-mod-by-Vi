package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import vi.modid.cakes.CakeTimers;
import vi.modid.client.CakeReminderClient;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.*;
import vi.modid.skyblock.SkyBlockLocation;
import java.nio.file.*;
import java.util.*;
public class CakeShot implements FabricClientGameTest {
    static Object get(Class<?> k, String f) { try { var x = k.getDeclaredField(f); x.setAccessible(true); return x.get(null); } catch (Exception e) { throw new RuntimeException(e); } }
    static void set(Class<?> k, String f, Object v) { try { var x = k.getDeclaredField(f); x.setAccessible(true); x.set(null, v); } catch (Exception e) { throw new RuntimeException(e); } }
    static void check(boolean b, String m) { System.out.println("CAKECHECK " + (b ? "ok " : "FAIL ") + m); }
    static final String PID = "d04512ba-75b1-4311-b215-7268b7cb1de9";
    static CakeTimers timers() { return (CakeTimers) get(CakeReminderClient.class, "TIMERS"); }
    static void onSkyBlock(ClientGameTestContext c, int n, String island) {
        for (int i = 0; i < n; i++) { c.runOnClient(mc -> { set(SkyBlockLocation.class, "ticks", 0); set(SkyBlockLocation.class, "island", island); }); c.waitTick(); }
    }
    @Override public void runTest(ClientGameTestContext c) {
        try (var w = c.worldBuilder().create()) {
            c.runOnClient(mc -> { mc.options.guiScale().set(2); Features.CENTURY_CAKES.debug.set(true); check(Features.CENTURY_CAKES.isEnabled(), "on from the start"); });
            w.getServer().runCommand("time set noon");
            w.getServer().runCommand("tellraw @a \"Profile ID: " + PID + "\"");
            for (String s : List.of("Yum! You gain +1\u272F Magic Find", "Big Yum! You refresh +10 Speed", "Big Yum! You refresh +10\u0444 Rift Time", "Yum! You gain +1 Vitality", "Yum! You gain +2 Strength"))
                w.getServer().runCommand("tellraw @a [{\"text\":\"" + s + "\",\"color\":\"green\"},\" for 48 hours!\"]");
            c.waitTicks(20);
            c.runOnClient(mc -> {
                var p = timers().plate(PID);
                check(p != null && p.ends.keySet().equals(Set.of("Magic Find", "Speed", "Rift Time", "Vitality", "Strength")), "chat read " + (p == null ? null : p.ends));
                try { System.out.println("CAKECHECK file " + Files.readString(FabricLoader.getInstance().getConfigDir().resolve("skyhub_cakes.json")).replaceAll("\\s+", " ")); } catch (Exception e) { check(false, "file " + e); }
                long soon = System.currentTimeMillis() + 25 * 60_000;
                p.ends.replaceAll((k, v) -> v - (47 * 3600_000L + 35 * 60_000L));
            });
            onSkyBlock(c, 230, "Hub");
            c.takeScreenshot("cake-soon");
            c.runOnClient(mc -> { check(timers().plate(PID).warnedFor > 0, "early warning given"); timers().plate(PID).ends.replaceAll((k, v) -> v - 3600_000L); });
            onSkyBlock(c, 60, "Catacombs");
            c.runOnClient(mc -> check(timers().plate(PID).remindedAt == 0, "waits in a dungeon"));
            onSkyBlock(c, 40, "Hub");
            c.runOnClient(mc -> check(timers().plate(PID).remindedCount == 5, "ran out reminder given"));
            c.takeScreenshot("cake-over");
            c.runOnClient(mc -> { set(SkyHubScreen.class, "selCategory", Category.ITEMS_PETS); set(SkyHubScreen.class, "query", "century cake"); @SuppressWarnings("unchecked") Set<String> x = (Set<String>) get(SkyHubScreen.class, "expanded"); x.add("century_cakes"); });
            c.setScreen(SkyHubScreen::new); c.waitTicks(5); c.takeScreenshot("cake-menu");
            c.setScreen(() -> null);
        }
    }
}
