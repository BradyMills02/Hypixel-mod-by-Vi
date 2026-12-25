package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import vi.modid.client.gui.*;
import vi.modid.core.*;
public class BetaShot implements FabricClientGameTest {
    static void check(boolean b, String m) { System.out.println("BETACHECK " + (b ? "ok " : "FAIL ") + m); }
    static void put(Object o, String f, Object v) { try { var x = SkyHubScreen.class.getDeclaredField(f); x.setAccessible(true); x.set(o, v); } catch (Exception e) { throw new RuntimeException(e); } }
    @Override public void runTest(ClientGameTestContext c) {
        c.runOnClient(mc -> mc.options.guiScale().set(2));
        c.setScreen(() -> null);
        try (var w = c.worldBuilder().create()) {
            w.getServer().runCommand("time set noon");
            c.waitTicks(40);
            c.runOnClient(mc -> {
                for (Feature f : FeatureRegistry.all()) f.setEnabled(true);
                System.out.println("BETACHECK features on: " + FeatureRegistry.all().size());
                check(FeatureRegistry.all().stream().map(Feature::id).distinct().count() == FeatureRegistry.all().size(), "feature ids are unique");
                for (Feature f : FeatureRegistry.all()) check(f.settings().stream().map(Setting::id).distinct().count() == f.settings().size(), "setting ids unique in " + f.id());
                check(FeatureRegistry.all().stream().flatMap(f -> f.settings().stream()).noneMatch(s -> s.id().equals("block_search")), "no block search");
                check(Features.MOD_SETTINGS.testMode.isDev() && Features.MOD_SETTINGS.testChecklist.isDev(), "test mode on Dev tab");
                check(!Features.DEPLOYABLES.debug.get(), "debug off");
                Features.MOD_SETTINGS.testMode.set(true);
                check(Features.DEPLOYABLES.debug.get() && !Features.DEPLOYABLES.debug.saved(), "test mode turns debug on");
            });
            c.waitTicks(200);
            c.takeScreenshot("beta-world");
            for (Category cat : Category.values()) {
                c.setScreen(() -> { var s = new SkyHubScreen(); put(s, "selCategory", cat); put(s, "selSub", null); return s; });
                c.waitTicks(5);
                if (cat == Category.DEV || cat == Category.COMBAT) c.takeScreenshot("beta-menu-" + cat.name().toLowerCase());
            }
            c.runOnClient(mc -> TestChecklistScreen.open()); c.waitTicks(5); c.takeScreenshot("beta-checklist");
            c.setScreen(() -> null);
            c.runOnClient(mc -> vi.modid.whatsnew.WhatsNew.open()); c.waitTicks(5); c.takeScreenshot("beta-whatsnew");
            c.setScreen(() -> null); c.waitTicks(40);
            c.runOnClient(mc -> { ConfigManager.save(); ConfigManager.load(); check(FeatureRegistry.all().stream().allMatch(Feature::isEnabled), "settings survive save and load"); });
            System.out.println("BETACHECK done");
        }
    }
}
