package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import vi.modid.alerts.Alerts;
import vi.modid.dungeons.DungeonAlertsFeature;
import vi.modid.dungeons.DungeonRun;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Dungeon alerts from Hypixel's chat lines (wording from memory; Dungeon Debug Log writes the real ones):
 *   "Name has obtained Wither Key!" / "A Wither Key was picked up!" (same for Blood Key)
 *   "The BLOOD DOOR has been opened!"
 *   "[BOSS] The Watcher: That will be enough for now."  (all blood mobs are out)
 *   "[BOSS] The Watcher: You have proven yourself. You may pass."  (blood cleared)
 *   "☠ Name was killed by X and became a ghost."  (also "☠ You were killed by ...")
 * Crypt reminder: at the boss entry (or after N minutes) while the tab list says fewer than 5 crypts.
 */
public final class DungeonAlertsClient {
    private static final Pattern KEY_BY = Pattern.compile("^(?:\\[[^]]+] )?(\\w{1,16}) has obtained (Wither|Blood) Key!?$");
    private static final Pattern KEY_ANY = Pattern.compile("^An? (Wither|Blood) Key was picked up!?$");
    private static final Pattern DEATH = Pattern.compile("^☠ (\\w{1,16}) (.+)$");

    private static DungeonAlertsFeature feature;
    private static boolean cryptReminded;
    private static Object lastLevel;
    private static long lastKeyAlert;

    private DungeonAlertsClient() {}

    public static void register(DungeonAlertsFeature f) {
        feature = f;
        DungeonRun.onChat(DungeonAlertsClient::onChat);
        DungeonRun.onBossEntry(() -> cryptCheck("Boss reached: "));
        ClientTickEvents.END_CLIENT_TICK.register(DungeonAlertsClient::tick);
    }

    private static void alert(String text, int color) {
        Alerts.show(text, color, true);
        if (feature.chatToo.get()) Chat.say(text);
    }

    private static void onChat(String s) {
        if (feature == null || !feature.isEnabled()) return;
        Matcher m;
        long now = System.currentTimeMillis();
        if (feature.keys.get() && (m = KEY_BY.matcher(s)).matches()) {
            lastKeyAlert = now;
            alert(m.group(2) + " Key picked up by " + m.group(1), m.group(2).equals("Blood") ? RED : GRAY);
        } else if (feature.keys.get() && (m = KEY_ANY.matcher(s)).matches()) {
            if (now - lastKeyAlert > 1500) alert(m.group(1) + " Key picked up", m.group(1).equals("Blood") ? RED : GRAY);
        } else if (feature.bloodOpen.get() && s.equals("The BLOOD DOOR has been opened!")) {
            alert("Blood door opened", RED);
        } else if (feature.watcherSpawned.get() && s.startsWith("[BOSS] The Watcher: That will be enough for now")) {
            alert("Watcher done spawning: clear blood!", GOLD);
        } else if (feature.bloodDone.get() && s.startsWith("[BOSS] The Watcher: You have proven yourself")) {
            alert("Blood cleared: portal open", GREEN);
        } else if (feature.deaths.get() && (m = DEATH.matcher(s)).matches() && s.contains("ghost")) {
            String who = m.group(1);
            alert((who.equals("You") ? "You" : who) + " died!", RED);
        }
    }

    private static void tick(Minecraft mc) {
        if (mc.level != lastLevel) { lastLevel = mc.level; cryptReminded = false; }
        if (feature == null || !feature.isEnabled() || cryptReminded) return;
        double mins = feature.cryptMinutes.get();
        if (mins <= 0 || !DungeonRun.running() || DungeonRun.bossEntry > 0) return;
        if (DungeonRun.elapsed() >= mins * 60_000) cryptCheck("");
    }

    private static void cryptCheck(String prefix) {
        if (feature == null || !feature.isEnabled() || !feature.crypts.get() || cryptReminded) return;
        if (!DungeonRun.inDungeon() || DungeonRun.crypts < 0 || DungeonRun.floor.equals("E")) return;
        cryptReminded = true;
        if (DungeonRun.crypts < 5) alert((prefix.isEmpty() ? "Only " : prefix + "only ") + DungeonRun.crypts + "/5 crypts", GOLD);
    }
}
