package vi.modid.client;

import vi.modid.core.Features;
import vi.modid.pets.PetText;
import vi.modid.pets.PetXp;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.Text;

import java.util.List;

/** Pet XP per hour, an extra line on the Active Pet panel. */
public final class PetXpClient {
    private static final PetXp XP = new PetXp();

    private PetXpClient() {}

    static boolean on() { return Features.PET_DISPLAY != null && Features.PET_DISPLAY.xpRate.get(); }

    static void register() {
        ChatFeed.register((message, overlay) -> {
            // equipping or despawning starts the rate again, also for two pets of one name
            if (!overlay && PetText.chat(Text.strip(message.getString()).trim()) != null) XP.reset();
        });
    }

    /** Called with the tab list's Pet lines, once a second. */
    static void sample(List<String> section) {
        if (!on()) return;
        PetXp.Reading r = PetXp.read(section);
        if (r != null) XP.add(r, System.currentTimeMillis());
    }

    static String line() { return XP.line(System.currentTimeMillis()); }
}
