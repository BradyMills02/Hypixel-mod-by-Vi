package vi.modid.test;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import vi.modid.client.gui.*;
import vi.modid.core.*;
import vi.modid.diana.*;
import java.nio.file.*;
public class EventsShot implements FabricClientGameTest {
    // all numbers here are made up
    static String ev(int year, int k, String extra) { return "{\"year\":"+year+",\"items\":{\"coins\":"+k*9000L+",\"Griffin Feather\":"+k/7+",\"Chimera\":"+k/900+",\"ChimeraLs\":1,\"Looting 7\":1,\"ANCIENT_CLAW\":"+k*18+",\"ENCHANTED_ANCIENT_CLAW\":"+k/5+",\"ENCHANTED_GOLD\":"+k*13+",\"SPHINX_SHARD\":"+k/30+",\"Hilt of Revelations\":"+k/50+",\"Total Burrows\":"+k+",\"scavengerCoins\":"+k*4000L+",\"fishCoins\":"+k*2000L+",\"time\":"+k*6000L+",\"CoA Coins\":"+k*1000L+"},\"mobs\":{\"Minos Inquisitor\":"+k/70+",\"Siamese Lynxes\":"+k/8+",\"Harpy\":"+k/12+"},\"lastTrackedAt\":0"+extra+"}"; }
    static void click(net.minecraft.client.Minecraft mc, double x, double y) { mc.gui.screen().mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false); }
    @Override public void runTest(ClientGameTestContext c) {
        c.runOnClient(mc -> {
            mc.options.guiScale().set(2);
            int y = SkyBlockTime.electionYear(System.currentTimeMillis());
            try {
                Path d = FabricLoader.getInstance().getConfigDir().resolve("sbo").resolve(mc.getUser().getProfileId().toString().replace("-", ""));
                Files.createDirectories(d);
                Files.writeString(d.resolve("pastDianaEvents.json"), "{\"profiles\":{\"p\":{\"events\":["+ev(y-9,1200,"")+","+ev(y-3,8000,"")+"]}}}");
                Files.writeString(d.resolve("dianaTrackerMayor.json"), "{\"profiles\":{\"p\":"+ev(y,3000,"")+"}}");
            } catch (Exception e) { throw new RuntimeException(e); }
            Features.DIANA.onChat("RARE DROP! You dug out a Griffin Feather!"); Features.DIANA.onChat("Wow! You dug out 25,000 coins!");
            DianaEventsScreen.open(Features.DIANA, false);
        });
        c.waitTicks(30); try { Thread.sleep(15000); } catch (InterruptedException e) {} c.waitTicks(40); c.takeScreenshot("events-before");
        c.runOnClient(mc -> { mc.gui.screen().onClose(); DianaEventsScreen.open(Features.DIANA, true); });
        c.waitTicks(30); c.takeScreenshot("events-list");
        c.runOnClient(mc -> { int w = mc.gui.screen().width, h = mc.gui.screen().height; int ph = Math.min(h - 12, 360), py = (h - ph) / 2; click(mc, w / 2.0, py + 27 + 16 * 2 + 5); });
        c.waitTicks(5); c.takeScreenshot("events-detail");
        c.runOnClient(mc -> { mc.gui.screen().mouseScrolled(0, 0, 0, -30); });
        c.waitTicks(5); c.takeScreenshot("events-detail2");
        c.runOnClient(mc -> { for (var e : Features.DIANA.pastEvents()) System.out.println("EVCHECK " + e.year() + " " + e.source() + " " + e.summary().burrows() + " " + e.summary().items());
            System.out.println("EVCHECK again " + Features.DIANA.importSbo(mc.getUser().getProfileId().toString()) + " " + Features.DIANA.summaryFor("Total").burrows());
            System.out.println("EVCHECK other " + Features.DIANA.importSbo("00000000-0000-0000-0000-000000000000"));
            mc.gui.screen().onClose(); mc.gui.screen().onClose(); });
    }
}
