package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import vi.modid.client.gui.SkyHubScreen;
import vi.modid.core.*;
import java.util.*;
public class DevTabShot implements FabricClientGameTest {
    static void set(String field, Object v) {
        try { var f = SkyHubScreen.class.getDeclaredField(field); f.setAccessible(true); f.set(null, v); }
        catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    @SuppressWarnings("unchecked") static Set<String> expanded() {
        try { var f = SkyHubScreen.class.getDeclaredField("expanded"); f.setAccessible(true); return (Set<String>) f.get(null); }
        catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    void shot(ClientGameTestContext c, String name) {
        c.setScreen(SkyHubScreen::new); c.waitTicks(5); c.takeScreenshot("devtab-" + name);
    }
    @Override public void runTest(ClientGameTestContext c) {
        c.runOnClient(mc -> {
            Set<Setting<?>> onCards = new HashSet<>();
            for (Feature d : FeatureRegistry.in(Category.DEV, null))
                for (var r : ((DevCard) d).rows()) { onCards.add(r.setting()); System.out.println("DEVROW " + d.name() + " | " + r.label()); }
            for (Feature f : FeatureRegistry.all()) for (Setting<?> s : f.settings()) {
                String t = (s.id() + " " + s.name()).toLowerCase(Locale.ROOT);
                if (s.isDev() != onCards.contains(s)) throw new AssertionError("misplaced " + f.id() + "." + s.id());
                if (!s.isDev() && (t.contains("debug") || t.contains("test") || t.contains("log"))) System.out.println("LEFT " + f.id() + "." + s.id() + " | " + s.name());
            }
            // the value is saved with its own feature and read back
            Features.HOOK_TIMER.debug.set(true); ConfigManager.save(); Features.HOOK_TIMER.debug.set(false); ConfigManager.load();
            if (!Features.HOOK_TIMER.debug.get()) throw new AssertionError("not kept");
            System.out.println("DEVCHECK ok, " + onCards.size() + " rows");
        });
        set("selCategory", Category.DEV);
        shot(c, "closed");
        expanded().addAll(List.of("dev_general", "dev_farming", "dev_fishing"));
        shot(c, "open");
        expanded().clear(); expanded().addAll(List.of("dev_mining")); shot(c, "mining");
        set("query", "hook timer"); shot(c, "search");
        set("query", ""); set("selCategory", Category.FISHING); expanded().add("hook_timer"); shot(c, "fishing");
        set("selCategory", Category.DUNGEONS); shot(c, "dungeons");
    }
}
