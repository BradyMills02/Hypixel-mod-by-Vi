package vi.modid.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import vi.modid.dungeons.DungeonRun;
import vi.modid.dungeons.SecretChimeFeature;
import vi.modid.skyblock.Text;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chimes when Hypixel's "3/7 Secrets" on the action bar goes up. The count is per room, so two readings are only
 * compared when they are close in time and from the same 32 block map cell: walking through a door always changes
 * cell, so another room's count can never set it off.
 */
public final class DungeonSecretChimeClient {
    private static final Pattern SECRETS = Pattern.compile("(\\d+)/(\\d+) Secrets");

    private static SecretChimeFeature feature;
    private static Object lastLevel;
    private static int found, total, col, row;
    private static long seenAt;

    private DungeonSecretChimeClient() {}

    public static void register(SecretChimeFeature f) {
        feature = f;
        vi.modid.skyblock.ChatFeed.register((message, overlay) -> {
            if (overlay && feature.isEnabled()) onActionBar(Text.strip(message.getString()));
        });
    }

    private static void onActionBar(String s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !DungeonRun.inDungeon() || DungeonRun.bossEntry > 0) return;
        Matcher m = SECRETS.matcher(s);
        if (!m.find()) return;
        int f = Integer.parseInt(m.group(1)), t = Integer.parseInt(m.group(2));
        int c = (int) Math.floor((mc.player.getX() + 200) / 32.0), r = (int) Math.floor((mc.player.getZ() + 200) / 32.0);
        long now = System.currentTimeMillis();
        boolean same = mc.level == lastLevel && c == col && r == row && t == total && now - seenAt < 3000;
        if (same && f > found) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.4f,
                    (float) (double) feature.volume.get()));
        }
        lastLevel = mc.level; col = c; row = r; total = t; seenAt = now;
        found = same ? Math.max(found, f) : f; // a flicker back to an older count must not chime twice
    }
}
