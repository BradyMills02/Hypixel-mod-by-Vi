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
    private static String profile = "";

    private PetXpClient() {}

    static boolean on() { return Features.PET_DISPLAY != null && Features.PET_DISPLAY.xpRate.get(); }

    static void register() {
        ChatFeed.register((message, overlay) -> {
            if (overlay) return;
            String line = Text.strip(message.getString()).trim();
            // equipping or despawning starts the rate again, also for two pets of one name
            if (PetText.chat(line) != null) XP.reset();
            // so does another profile (the line is also sent on every server change, with the same id)
            else if (line.startsWith("Profile ID: ") && !line.equals(profile)) {
                profile = line;
                XP.reset();
            }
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
