package vi.modid.hunting;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Watches the shard items in your inventory so your saved counts stay right between Hunting Box visits:
 * <ul>
 *   <li>Right-clicking a shard item syphons it (the whole stack, or several) into the Hunting Box. When a shard you
 *       were holding leaves your inventory right after a right-click (or a chat message about syphoning), that many
 *       are added to the Hunting Box count.</li>
 *   <li>Shard items you're carrying are also counted live (never saved) so tooltips can show them.</li>
 * </ul>
 * Only watches; it never clicks or uses anything. Dropping a shard (Q), moving it into a chest/backpack, or switching
 * servers doesn't count, because those don't follow a right-click on that shard with no menu open.
 */
public final class ShardSyphonWatcher {
    private static final Logger LOGGER = LoggerFactory.getLogger("skyhub");
    /** How long (ticks) after a right-click / syphon chat line an inventory drop still counts as a syphon. */
    private static final int WINDOW = 40;

    private record Pending(String id, int amount, int tick) {}

    private static BooleanSupplier debug = () -> false;
    private static Map<String, Integer> carried = new HashMap<>();
    private static final List<Pending> pending = new ArrayList<>();
    private static String lastHeld = null;
    private static Player lastPlayer;
    private static Object lastLevel;
    private static int tick, lastUse = -1000, lastDrop = -1000, lastSyphonChat = -1000;
    private static boolean wasInMenu = true;

    private ShardSyphonWatcher() {}

    public static void setDebug(BooleanSupplier d) { debug = d; }

    /** Shard items of this id in your inventory right now (not saved, not part of {@link ShardOwnership}). */
    public static int carried(String id) { return carried.getOrDefault(id, 0); }

    /** Call every client tick. */
    public static void tick(Minecraft mc) {
        tick++;
        Player player = mc.player;
        ShardData data = ShardData.get();
        if (player == null || mc.level == null || !data.loaded()) {
            reset();
            return;
        }
        boolean inMenu = mc.gui.screen() != null;
        if (!inMenu) {
            if (mc.options.keyUse.isDown()) lastUse = tick;
            if (mc.options.keyDrop.isDown()) lastDrop = tick;
        }

        Map<String, Integer> now = count(player.getInventory(), data);
        boolean fresh = player != lastPlayer || mc.level != lastLevel;
        // only compare two ticks that both had no menu open: in menus items move around for other reasons
        if (!fresh && !inMenu && !wasInMenu) {
            for (Map.Entry<String, Integer> e : carried.entrySet()) {
                int drop = e.getValue() - now.getOrDefault(e.getKey(), 0);
                if (drop <= 0) continue;
                if (!e.getKey().equals(lastHeld)) {
                    log("ignored: {} x{} left your inventory but you weren't holding it", e.getKey(), drop);
                } else if (tick - lastDrop <= 2) {
                    log("ignored: {} x{} dropped (Q)", e.getKey(), drop);
                } else if (tick - lastUse <= 5 || tick - lastSyphonChat <= WINDOW) {
                    syphoned(e.getKey(), drop, "right-click");
                } else {
                    pending.add(new Pending(e.getKey(), drop, tick)); // wait for a syphon chat line
                    log("waiting: {} x{} left your inventory, counting it if a syphon message follows", e.getKey(), drop);
                }
            }
        }
        pending.removeIf(p -> tick - p.tick() > WINDOW);

        carried = now;
        ItemStack held = player.getMainHandItem();
        lastHeld = held.isEmpty() ? null : idOf(held, data);
        lastPlayer = player;
        lastLevel = mc.level;
        wasInMenu = inMenu;
    }

    /** Call with every (stripped) game chat line. */
    public static void onChat(String msg) {
        // "You sent 6 Grove Shards to your Hunting Box." confirms a right-click too, when the server is slow
        boolean sent = msg.startsWith("You sent ") && msg.contains("to your Hunting Box");
        if (!sent && !msg.toLowerCase(Locale.ROOT).contains("syphon")) return;
        log("syphon chat: {}", msg);
        lastSyphonChat = tick;
        for (Iterator<Pending> it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            syphoned(p.id(), p.amount(), "chat");
            it.remove();
        }
    }

    private static void syphoned(String id, int amount, String why) {
        ShardOwnership.addToBox(id, amount);
        ShardOwnership.save();
        log("counted: syphoned {} x{} into the Hunting Box ({})", id, amount, why);
    }

    private static Map<String, Integer> count(Inventory inv, ShardData data) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            String id = idOf(s, data);
            if (id != null) m.merge(id, s.getCount(), Integer::sum);
        }
        return m;
    }

    private static String idOf(ItemStack s, ShardData data) {
        String name = ShardMenuReader.strip(s.getHoverName().getString());
        if (!name.contains("Shard")) return null;
        ShardData.Shard shard = data.findInText(name);
        return shard == null ? null : shard.id;
    }

    private static void reset() {
        carried = new HashMap<>();
        pending.clear();
        lastHeld = null;
        lastPlayer = null;
        lastLevel = null;
        wasInMenu = true;
    }

    private static void log(String fmt, Object... args) {
        if (debug.getAsBoolean()) LOGGER.info("[shard syphon] " + fmt, args);
    }
}
