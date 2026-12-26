package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.combat.AbilityCooldownFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Sidebar;
import vi.modid.skyblock.Text;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Item ability cooldowns, from what Hypixel shows you:
 *  - the abilities and their cooldowns come from the lore of the items in your hotbar
 *    ("Ability: Instant Heal  RIGHT CLICK" ... "Mana Cost: 70" ... "Cooldown: 1s");
 *  - a use is seen when the action bar shows "-70 Mana (Instant Heal)", or, for abilities that cost no mana,
 *    when you right-click with the item. A right-click with a mana ability also counts unless Hypixel answers
 *    "not enough mana" or "on cooldown" within a moment;
 *  - "This ability is on cooldown for 3s." corrects the timer to what Hypixel says.
 * Dungeon class and pickaxe abilities announce themselves ("... is now available!"): a running timer for that
 * ability ends there, and it is passed on as an alert.
 * Hotbar: each hotbar slot whose item has an ability cooling down gets a countdown (and a darkening that shrinks as
 * the cooldown runs out), so you can see it at a glance while swapping items, wherever you are.
 * Hints: low health while a heal ability is ready, and big abilities ready when your slayer boss spawns.
 * Chat and lore wording is from memory of the game; the debug toggle logs the real lines. Never uses anything for you.
 */
public final class AbilityCooldownClient {
    private static final Pattern ABILITY = Pattern.compile(
            "^(?:Item )?Ability: (.+?)(?:\\s+((?:SNEAK )?(?:HOLD )?(?:RIGHT|LEFT) CLICK|SNEAK))?$");
    private static final Pattern COOLDOWN = Pattern.compile("^Cooldown: (.+)$");
    private static final Pattern MANA = Pattern.compile("^Mana Cost: ([\\d,]+)");
    private static final Pattern DURATION_PART = Pattern.compile("([\\d.]+)\\s*([hms])");
    private static final Pattern MANA_USE = Pattern.compile("-([\\d,.]+) Mana \\(([^)]+)\\)");
    private static final Pattern HEALTH = Pattern.compile("([\\d,]+)/([\\d,]+)[❤\\uE010]");
    private static final Pattern ON_COOLDOWN = Pattern.compile("on cooldown for ([\\d.]+)s", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_MANA = Pattern.compile("not have enough mana|not enough mana", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLASS_READY = Pattern.compile("^(.+) is now available!$");
    private static final long PENDING_MS = 700, SAME_USE_MS = 1500, READY_SHOWN_MS = 3000, HEAL_HINT_EVERY_MS = 8000,
            BOSS_HINT_DELAY_MS = 1500, ARRIVAL_MS = 5000, ARRIVAL_MAX_MS = 20_000;

    record Ability(String name, String click, long cooldownMs, int mana, String item) {}

    private static AbilityCooldownFeature feature;
    private static int ticks;
    private static final Map<String, Ability> known = new LinkedHashMap<>();
    private static final Map<String, Long> started = new LinkedHashMap<>(), readyAt = new LinkedHashMap<>(),
            justReady = new LinkedHashMap<>();
    private static String knownKey = "";
    /** Lower-case names of abilities on items you are carrying (hotbar + inventory). The panel and the ready
     *  reminders only cover these, so a timer for something you no longer carry stays out of the way. */
    private static final Set<String> carried = new HashSet<>();
    private static boolean useWasDown;
    private static Ability pending;
    private static long pendingAt;
    private static String lastBarAbility, lastLoggedBar = "";
    private static long barHealthAt, lastHealHint, bossHintAt;
    private static double barHealth = 1;
    /** The world the health is read in, when you got there, and whether your health there can be trusted yet. */
    private static Object healthWorld;
    private static long healthWorldAt;
    private static boolean healthSettled;
    private static boolean bossUp;
    private static ItemStack icon;
    /** Per hotbar slot: the stack last parsed and its abilities, so lore is only read again when the slot changes. */
    private static final ItemStack[] slotStack = new ItemStack[9];
    @SuppressWarnings("unchecked")
    private static final List<Ability>[] slotAbilities = new List[9];
    private static final int SHADE = 0x90000000, OUTLINE = 0xFF000000;

    private AbilityCooldownClient() {}

    public static void register(AbilityCooldownFeature f) {
        feature = f;
        // ALLOW_GAME in an early phase: Chat Cleanup hides "on cooldown" lines, and a hidden line never reaches GAME
        Identifier early = Identifier.fromNamespaceAndPath(SkyHubClient.MOD_ID, "ability_cooldowns");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            if (!feature.isEnabled()) return true;
            String s = Text.strip(message.getString());
            if (overlay) onActionBar(s); else onChat(s);
            return true;
        });
        ClientTickEvents.END_CLIENT_TICK.register(AbilityCooldownClient::tick);
        HudManager.register(new HudWidget("Ability Cooldowns", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.panel.get() && anyCarriedOnPanel(),
                AbilityCooldownClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP));
        // drawn right after the vanilla hotbar so it sits on top of the items, and moves with the hotbar
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR,
                Identifier.fromNamespaceAndPath(SkyHubClient.MOD_ID, "ability_hotbar"), AbilityCooldownClient::hotbar);
    }

    // ---------------------------------------------------------------- lore

    /** Every ability on an item with its cooldown and mana cost. Abilities without a "Cooldown:" line get 0. */
    static List<Ability> abilities(ItemStack stack) {
        List<Ability> out = new ArrayList<>();
        if (stack.isEmpty()) return out;
        String item = Text.name(stack);
        String name = null, click = "";
        long cd = 0;
        int mana = 0;
        for (String line : Text.lore(stack)) {
            Matcher m = ABILITY.matcher(line);
            if (m.matches()) {
                if (name != null) out.add(new Ability(name, click, cd, mana, item));
                name = m.group(1).trim();
                click = m.group(2) == null ? "" : m.group(2);
                cd = 0;
                mana = 0;
                continue;
            }
            if (name == null) continue;
            Matcher c = COOLDOWN.matcher(line);
            if (c.find()) { cd = duration(c.group(1)); continue; }
            Matcher mm = MANA.matcher(line);
            if (mm.find()) mana = (int) Text.amount(mm.group(1));
        }
        if (name != null) out.add(new Ability(name, click, cd, mana, item));
        return out;
    }

    /** "10s" / "1m 30s" / "0.5s" -> ms. */
    static long duration(String s) {
        Matcher m = DURATION_PART.matcher(s);
        double total = 0;
        while (m.find()) {
            double v;
            try { v = Double.parseDouble(m.group(1)); } catch (NumberFormatException e) { continue; }
            total += switch (m.group(2)) { case "h" -> v * 3_600_000; case "m" -> v * 60_000; default -> v * 1000; };
        }
        return Math.round(total);
    }

    // ---------------------------------------------------------------- events

    private static void onActionBar(String s) {
        long now = System.currentTimeMillis();
        Matcher h = HEALTH.matcher(s);
        if (h.find()) {
            long cur = Text.amount(h.group(1)), max = Text.amount(h.group(2));
            if (max > 0) { barHealth = (double) cur / max; barHealthAt = now; }
        }
        Matcher m = MANA_USE.matcher(s);
        String barAbility = m.find() ? m.group(2).trim() : null;
        if (feature.debug.get() && s.contains("(") && !s.equals(lastLoggedBar)) {
            lastLoggedBar = s;
            SkyHubClient.LOGGER.info("[ability cd] action bar '{}'", s);
        }
        // the action bar repeats the same text for a while: only the moment it appears is a use
        if (barAbility != null && !barAbility.equals(lastBarAbility)) {
            Ability a = find(barAbility);
            if (a != null) {
                if (pending != null && pending.name().equals(a.name())) pending = null;
                Long st = started.get(a.name());
                if (st == null || now - st > SAME_USE_MS) start(a, now, "action bar");
            } else if (feature.debug.get()) {
                SkyHubClient.LOGGER.info("[ability cd] '{}' used but not found in hotbar lore", barAbility);
            }
        }
        lastBarAbility = barAbility;
    }

    private static void onChat(String s) {
        long now = System.currentTimeMillis();
        String low = s.toLowerCase(Locale.ROOT);
        if (feature.debug.get() && (low.contains("cooldown") || low.contains("mana") || low.contains("available")))
            SkyHubClient.LOGGER.info("[ability cd] chat '{}'", s);

        Matcher cd = ON_COOLDOWN.matcher(s);
        if (cd.find()) {
            Ability a = pending != null ? pending : heldRightClick(Minecraft.getInstance());
            pending = null;
            if (a == null) return;
            long left;
            try { left = Math.round(Double.parseDouble(cd.group(1)) * 1000); } catch (NumberFormatException e) { return; }
            started.putIfAbsent(a.name(), now);
            readyAt.put(a.name(), now + left); // Hypixel knows best (cooldown reductions, rounding)
            justReady.remove(a.name());
            return;
        }
        if (NO_MANA.matcher(s).find()) { pending = null; return; }

        Matcher cls = CLASS_READY.matcher(s);
        if (cls.matches() && s.length() < 60) nowAvailable(cls.group(1).trim(), now);
    }

    /** "X is now available!": ends a timer still running for X (it was ready early), with one alert only. */
    private static void nowAvailable(String name, long now) {
        if (justReady.keySet().stream().anyMatch(name::equalsIgnoreCase)) return; // our own timer just said it
        boolean wanted = feature.classAbilities.get();
        for (Iterator<String> it = readyAt.keySet().iterator(); it.hasNext(); ) {
            String n = it.next();
            if (!n.equalsIgnoreCase(name)) continue;
            it.remove();
            justReady.put(n, now);
            if (pending != null && pending.name().equals(n)) pending = null;
            Ability a = known.get(n);
            if (a != null && a.cooldownMs() >= feature.minCooldown.get() * 1000 && isCarried(n)) wanted = true;
            break;
        }
        if (wanted) remind(name);
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        long now = System.currentTimeMillis();
        ticks++;

        if (ticks % 20 == 0) scanHotbar(mc);

        // right-click with an ability item
        boolean useDown = mc.options.keyUse.isDown() && mc.gui.screen() == null;
        if (useDown && !useWasDown) {
            Ability a = heldRightClick(mc);
            if (a != null && a.cooldownMs() > 0 && !readyAt.containsKey(a.name())) {
                if (a.mana() == 0) start(a, now, "right click");
                else { pending = a; pendingAt = now; }
            }
        }
        useWasDown = useDown;
        if (pending != null && now - pendingAt > PENDING_MS) {
            Long st = started.get(pending.name());
            if (!readyAt.containsKey(pending.name()) && (st == null || now - st > SAME_USE_MS)) start(pending, pendingAt, "right click");
            pending = null;
        }

        // cooldowns ending
        for (Iterator<Map.Entry<String, Long>> it = readyAt.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            if (now < e.getValue()) continue;
            it.remove();
            justReady.put(e.getKey(), now);
            Ability a = known.get(e.getKey());
            Long st = started.get(e.getKey());
            long cdMs = a != null ? a.cooldownMs() : st != null ? now - st : 0;
            if (cdMs >= feature.minCooldown.get() * 1000 && isCarried(e.getKey())) remind(e.getKey());
        }
        justReady.values().removeIf(t -> now - t > READY_SHOWN_MS);

        if (ticks % 10 == 0) {
            healHint(mc, now);
            bossCheck(mc, now);
        }
        if (bossHintAt > 0 && now >= bossHintAt) { bossHintAt = 0; bossHint(); }
    }

    // ---------------------------------------------------------------- helpers

    private static void scanHotbar(Minecraft mc) {
        Map<String, Ability> found = new LinkedHashMap<>();
        Inventory inv = mc.player.getInventory();
        Set<String> nowCarried = new HashSet<>();
        for (int i = 0; i < Inventory.INVENTORY_SIZE && i < inv.getContainerSize(); i++)
            for (Ability a : abilities(inv.getItem(i))) nowCarried.add(a.name().toLowerCase(Locale.ROOT));
        if (feature.debug.get() && !nowCarried.equals(carried)) SkyHubClient.LOGGER.info("[ability cd] carried abilities {}", nowCarried);
        carried.clear();
        carried.addAll(nowCarried);
        for (int i = 0; i < 9 && i < inv.getContainerSize(); i++)
            for (Ability a : abilities(inv.getItem(i))) found.putIfAbsent(a.name(), a);
        String key = found.values().toString();
        if (key.equals(knownKey)) return;
        knownKey = key;
        // keep abilities that left the hotbar while a timer is still running for them
        known.keySet().removeIf(n -> !found.containsKey(n) && !readyAt.containsKey(n));
        known.putAll(found);
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[ability cd] hotbar abilities {}", found.values());
    }

    /** The held item's right-click ability (the SNEAK one while sneaking, if it has one). */
    private static Ability heldRightClick(Minecraft mc) {
        if (mc.player == null) return null;
        boolean sneaking = mc.player.isShiftKeyDown();
        Ability plain = null, sneak = null;
        for (Ability a : abilities(mc.player.getMainHandItem())) {
            if (!a.click().contains("RIGHT CLICK")) continue;
            if (a.click().startsWith("SNEAK")) { if (sneak == null) sneak = a; }
            else if (plain == null) plain = a;
        }
        return sneaking && sneak != null ? sneak : plain;
    }

    private static Ability find(String name) {
        Ability a = known.get(name);
        if (a != null) return a;
        for (Ability k : known.values()) if (k.name().equalsIgnoreCase(name)) return k;
        return null;
    }

    private static void start(Ability a, long at, String why) {
        if (a.cooldownMs() <= 0) return;
        started.put(a.name(), at);
        readyAt.put(a.name(), at + a.cooldownMs());
        justReady.remove(a.name());
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[ability cd] started '{}' {}ms ({})", a.name(), a.cooldownMs(), why);
    }

    private static void remind(String name) {
        if (feature.readyAlert.get()) Alerts.show(name + " ready!", GREEN, false);
        if (feature.readySound.get()) Alerts.ding(1.4f);
        if (feature.readyChat.get()) Chat.say("§a" + name + " §7is ready");
    }

    private static boolean ready(Ability a) { return a.cooldownMs() > 0 && !readyAt.containsKey(a.name()); }

    private static void healHint(Minecraft mc, long now) {
        // Right after a server switch Hypixel is still loading your stats, so your health can look low when it is not.
        // Wait a few seconds, then until it has looked fine once. If it stays low for longer, it really is low.
        if (mc.level != healthWorld) {
            healthWorld = mc.level;
            healthWorldAt = now;
            healthSettled = false;
            barHealthAt = 0; // that reading was from the last server
        }
        long here = now - healthWorldAt;
        if (here < ARRIVAL_MS) return;
        if (!feature.healHint.get() || now - lastHealHint < HEAL_HINT_EVERY_MS) return;
        boolean fromBar = now - barHealthAt < 3000;
        double ratio = fromBar ? barHealth
                : mc.player.getMaxHealth() > 0 ? mc.player.getHealth() / mc.player.getMaxHealth() : 1;
        boolean low = ratio * 100 < feature.healAt.get();
        if (!low || here >= ARRIVAL_MAX_MS) healthSettled = true;
        if (ratio <= 0 || !low || !healthSettled) return;
        for (Ability a : known.values()) {
            if (!a.name().toLowerCase(Locale.ROOT).contains("heal") || !ready(a)) continue;
            lastHealHint = now;
            Alerts.show("Low health: use " + a.name() + "!", ORANGE, false);
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[ability cd] low health hint at {}% from the {}, {}s after arriving",
                    Math.round(ratio * 100), fromBar ? "action bar" : "hearts", here / 1000);
            if (feature.readySound.get()) Alerts.ding(0.8f);
            return;
        }
    }

    private static void bossCheck(Minecraft mc, long now) {
        boolean up = false;
        for (String l : Sidebar.lines(mc)) if (l.toLowerCase(Locale.ROOT).contains("slay the boss")) { up = true; break; }
        if (up && !bossUp && feature.bossHint.get()) bossHintAt = now + BOSS_HINT_DELAY_MS; // after the spawn alert
        bossUp = up;
    }

    private static void bossHint() {
        List<String> names = new ArrayList<>();
        for (Ability a : known.values())
            if (a.cooldownMs() >= feature.bigCooldown.get() * 1000 && ready(a)) names.add(a.name());
        if (names.isEmpty()) return;
        String list = String.join(", ", names);
        Alerts.show("Boss up: use " + list + "!", GOLD, false);
        Chat.say("§6Boss spawned: §e" + list + " §7ready");
    }

    // ---------------------------------------------------------------- hotbar

    private static void hotbar(GuiGraphicsExtractor g, DeltaTracker dt) {
        if (feature == null || !feature.isEnabled() || !feature.hotbar.get() || readyAt.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator()) return;
        Inventory inv = mc.player.getInventory();
        Font font = mc.font;
        long now = System.currentTimeMillis();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        for (int i = 0; i < 9 && i < inv.getContainerSize(); i++) {
            // the longest cooldown still running among this item's abilities
            long left = 0, total = 0;
            for (Ability a : slotAbilities(i, inv.getItem(i))) {
                Long at = readyAt.get(a.name());
                if (at == null || at - now <= left) continue;
                left = at - now;
                Long st = started.get(a.name());
                total = st != null && at > st ? at - st : a.cooldownMs();
            }
            if (left <= 0) continue;
            // same spot vanilla draws the slot's item (16x16)
            int x = sw / 2 - 90 + i * 20 + 2, y = sh - 16 - 3;
            if (feature.hotbarShade.get() && total > 0) {
                int h = (int) Math.ceil(16.0 * Math.min(1.0, (double) left / total));
                g.fill(x, y + 16 - h, x + 16, y + 16, SHADE);
            }
            String s = hotbarText(left);
            int tx = x + 8 - font.width(s) / 2 + 1, ty = y + 4;
            int col = left < 3000 ? YELLOW_TEXT : WHITE;
            // a black outline keeps the number readable over any item
            g.text(font, s, tx - 1, ty, OUTLINE, false);
            g.text(font, s, tx + 1, ty, OUTLINE, false);
            g.text(font, s, tx, ty - 1, OUTLINE, false);
            g.text(font, s, tx, ty + 1, OUTLINE, false);
            g.text(font, s, tx, ty, col, false);
        }
    }

    private static final int YELLOW_TEXT = 0xFFFFFF55;

    private static List<Ability> slotAbilities(int slot, ItemStack stack) {
        if (slotStack[slot] != stack || slotAbilities[slot] == null) {
            slotStack[slot] = stack;
            slotAbilities[slot] = abilities(stack);
        }
        return slotAbilities[slot];
    }

    /** Short enough to fit on a slot: "1m", "45", "12", "4.2". */
    static String hotbarText(long ms) {
        if (ms >= 60_000) return (ms + 59_999) / 60_000 + "m";
        if (ms >= 10_000) return String.valueOf((ms + 999) / 1000);
        return String.format(Locale.ROOT, "%.1f", ms / 1000.0);
    }

    // ---------------------------------------------------------------- panel

    private static boolean isCarried(String name) { return carried.contains(name.toLowerCase(Locale.ROOT)); }

    private static boolean anyCarriedOnPanel() {
        for (String n : readyAt.keySet()) if (isCarried(n)) return true;
        for (String n : justReady.keySet()) if (isCarried(n)) return true;
        return false;
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CLOCK);
        Panel p = new Panel("Abilities", AQUA, icon);
        if (preview) {
            p.line("Raging Wind", WHITE, "", WHITE, "14.2s", ORANGE);
            p.line("Instant Heal", WHITE, "", WHITE, "Ready", GREEN);
            return p.build();
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : readyAt.entrySet())
            if (isCarried(e.getKey())) p.line(e.getKey(), WHITE, "", WHITE, left(e.getValue() - now), ORANGE);
        for (String n : justReady.keySet()) if (isCarried(n)) p.line(n, WHITE, "", WHITE, "Ready", GREEN);
        return p.isEmpty() ? null : p.build();
    }

    private static String left(long ms) {
        if (ms < 0) ms = 0;
        return ms >= 60_000 ? Text.duration(ms) : String.format(Locale.ROOT, "%.1fs", ms / 1000.0);
    }
}
