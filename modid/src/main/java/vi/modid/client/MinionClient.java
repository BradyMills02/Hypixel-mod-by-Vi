package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.EntityHitResult;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.minions.MinionFuel;
import vi.modid.minions.MinionFuelFeature;
import vi.modid.minions.MinionStore;
import vi.modid.minions.MinionStore.Minion;
import vi.modid.skyblock.Text;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Glue for {@link MinionFuelFeature}. When you open a minion's menu ("Inferno Minion XI") we work out which minion it
 * is from the armor stand you just looked at, read the item in its fuel slot (name, stack size and Hypixel's
 * remaining-time line) and remember it. The HUD panel then counts every minion's fuel down in real time.
 * Nothing here clicks, moves items or sends anything to the server.
 */
public final class MinionClient {
    private static final Pattern MINION_TITLE = Pattern.compile("^(.+ Minion) ([IVX]{1,5})$");
    /** In Hypixel's minion menu the fuel sits in the left column, third row (slot 19). */
    private static final int FUEL_SLOT = 19;
    private static final long TARGET_MEMORY_MS = 4000;
    private static final double NEAR = 6.0;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ROOT);

    private static MinionFuelFeature feature;
    private static ItemStack icon;

    // the minion armor stand under your crosshair most recently (before the menu opened)
    private static BlockPos lastTarget;
    private static long lastTargetAt;

    // the minion you are at until the screen closes, also while you are in one of its own menus (upgrades, skins...)
    private static String visitKey, visitName;

    // the minion menu that's open now
    private static String openTitle = "";
    private static String openKey;
    private static Slot openFuelSlot;
    private static boolean dirty;
    private static String lastLog = "";
    private static int ticks, openedAt;
    private static long openedMs;
    private static String invFuelName = "";
    private static int invFuelCount = -1;
    private static final java.util.Set<String> unreadLogged = new java.util.HashSet<>();

    private MinionClient() {}

    public static void register(MinionFuelFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(MinionClient::tick);
        ItemTooltipCallback.EVENT.register((stack, context, type, lines) -> {
            if (feature.isEnabled() && feature.tooltip.get()) onTooltip(stack, lines);
        });
        HudManager.register(new HudWidget("Minion Fuel", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.showPanel.get() && !MinionStore.isEmpty()
                        && (!f.onlyOnIsland.get() || vi.modid.skyblock.SkyBlockLocation.is("Private Island")),
                MinionClient::panel)
                .where(HudWidget.Where.PRIVATE_ISLAND).when(HudWidget.When.ALWAYS));
    }

    /** True while a minion's menu ("Snow Minion XI") is open. */
    public static boolean minionMenuOpen() { return !openTitle.isEmpty(); }

    /** Which minion's menu is open (its armor stand position key), or null if none / not worked out. */
    public static String openMinionKey() { return openKey; }

    // ------------------------------------------------------------------ reading the minion menu

    private static void tick(Minecraft mc) {
        boolean fuelOn = feature != null && feature.isEnabled();
        boolean profitOn = MinionProfitClient.enabled();
        if ((!fuelOn && !profitOn) || mc.player == null || mc.level == null) {
            closeMenu();
            visitKey = null;
            return;
        }
        ticks++;
        Screen screen = mc.gui.screen();
        if (screen == null) {
            visitKey = null;
            if (mc.hitResult instanceof EntityHitResult ehr && isArmorStand(ehr.getEntity())) {
                lastTarget = ehr.getEntity().blockPosition();
                lastTargetAt = System.currentTimeMillis();
            }
        }

        String title = screen instanceof AbstractContainerScreen<?> cs ? Text.strip(cs.getTitle().getString()) : "";
        Matcher m = MINION_TITLE.matcher(title);
        if (!m.matches()) {
            closeMenu();
        } else {
            AbstractContainerScreen<?> cs = (AbstractContainerScreen<?>) screen;
            if (!title.equals(openTitle)) {
                closeMenu();
                openTitle = title;
                if (visitKey == null || !m.group(1).equals(visitName)) visitKey = findMinion(mc);
                visitName = m.group(1);
                openKey = visitKey;
                openedAt = ticks;
                openedMs = System.currentTimeMillis();
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[minion fuel] opened '{}' -> minion at {}", title, openKey);
            }
            if (openKey != null && menuLoaded(cs)) {
                // wait half a second so Hypixel has filled the menu in before we read the fuel
                if (fuelOn && ticks - openedAt >= 10 && ticks % 5 == 0) read(cs, m.group(1), m.group(2));
                // but watch the storage from the first moment, or a quick Collect All empties it unseen
                if (profitOn && MinionProfitClient.read(cs, openKey, m.group(1), m.group(2))) dirty = true;
            }
        }

        if (fuelOn && ticks % 20 == 0) checkAlerts(mc);
    }

    private static void closeMenu() {
        if (openKey != null && MinionProfitClient.closed(openKey, openedMs)) dirty = true;
        if (dirty) MinionStore.save();
        dirty = false;
        openTitle = "";
        openKey = null;
        openFuelSlot = null;
        invFuelName = "";
        invFuelCount = -1;
    }

    /** True once the minion menu has its buttons in (an empty menu means Hypixel hasn't sent it yet). */
    private static boolean menuLoaded(AbstractContainerScreen<?> cs) {
        int items = 0;
        for (Slot s : cs.getMenu().slots) if (!(s.container instanceof Inventory) && !s.getItem().isEmpty()) items++;
        return items >= 5;
    }

    private static boolean isArmorStand(Entity e) {
        return e != null && EntityType.getKey(e.getType()).getPath().equals("armor_stand");
    }

    /** Key of the minion whose menu just opened: the armor stand you right-clicked, else the nearest minion-looking one. */
    private static String findMinion(Minecraft mc) {
        BlockPos pos = null;
        if (lastTarget != null && System.currentTimeMillis() - lastTargetAt <= TARGET_MEMORY_MS) pos = lastTarget;
        if (pos == null) {
            double best = NEAR * NEAR;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (!isArmorStand(e) || !(e instanceof LivingEntity le)) continue;
                if (le.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) continue;
                double d = e.distanceToSqr(mc.player);
                if (d < best) { best = d; pos = e.blockPosition(); }
            }
        }
        return pos == null ? null : MinionStore.key(pos.getX(), pos.getY(), pos.getZ());
    }

    private static void read(AbstractContainerScreen<?> cs, String name, String tier) {
        ItemStack fuel = ItemStack.EMPTY;
        Slot fuelSlot = null;
        // the fuel slot first, then anything in the left-hand columns that is clearly fuel
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory || s.index != FUEL_SLOT) continue;
            fuelSlot = s;
            if (isFuel(s.getItem())) fuel = s.getItem();
        }
        if (fuel.isEmpty()) {
            for (Slot s : cs.getMenu().slots) {
                if (s.container instanceof Inventory || s.index % 9 > 1 || s.index >= 54) continue;
                if (isFuel(s.getItem())) { fuel = s.getItem(); fuelSlot = s; break; }
            }
        }
        openFuelSlot = fuel.isEmpty() ? null : fuelSlot;
        debugLog(cs, fuelSlot);

        long now = System.currentTimeMillis();
        String[] p = openKey.split(",");
        Minion old = MinionStore.get(openKey);
        Minion mn = new Minion();
        mn.name = name;
        mn.tier = tier;
        mn.x = Integer.parseInt(p[0]);
        mn.y = Integer.parseInt(p[1]);
        mn.z = Integer.parseInt(p[2]);
        mn.readAt = now;

        // How many of this fuel left your inventory since the last look: that's fuel you just put in. Legendary
        // Inferno fuel doesn't stack in your inventory, so the minion's slot only ever shows "1" however many you add.
        int added = 0;
        String fuelName = fuel.isEmpty() ? "" : Text.name(fuel);
        int inv = fuelName.isEmpty() ? -1 : countInInventory(cs, fuelName);
        if (!fuelName.isEmpty() && fuelName.equals(invFuelName) && invFuelCount > inv) added = invFuelCount - inv;
        invFuelName = fuelName;
        invFuelCount = inv;

        if (!fuel.isEmpty()) {
            List<String> lore = Text.lore(fuel);
            Long each = MinionFuel.durationOf(fuelName);
            Integer loreCount = MinionFuel.parseCount(lore);
            int count = Math.max(fuel.getCount(), loreCount == null ? 0 : loreCount);
            MinionFuel.Remaining r = MinionFuel.parseRemaining(lore);
            mn.fuel = fuelName;
            mn.fuelCount = count;
            boolean sameFuel = old != null && old.name.equals(mn.name) && old.fuel.equals(fuelName);
            if (r != null && r.ms() > 0) {
                mn.remainingAtRead = r.ms();
                mn.coarse = r.coarse();
                // Hypixel only showing whole days: keep our own finer countdown while it still fits that reading
                if (r.coarse() && r.ms() != MinionFuel.INFINITE && sameFuel && old.coarse && added == 0) {
                    long left = old.remaining(now);
                    if (left > 0 && left <= r.ms() && r.ms() - left < MinionFuel.DAY) mn.remainingAtRead = left;
                }
            } else if (each != null) {
                mn.estimated = true;
                if (each == MinionFuel.INFINITE) {
                    mn.remainingAtRead = MinionFuel.INFINITE;
                } else {
                    long left = sameFuel && old.estimated ? old.remaining(now) : 0;
                    // The fuel is still in the slot, so it can't be out: if our count ran down, start again from it.
                    if (left <= 0) left = each * count;
                    else left += each * added;
                    mn.remainingAtRead = left;
                    mn.fuelCount = sameFuel ? Math.max(count, (int) Math.ceil((double) left / each)) : count;
                }
                logUnreadFuel(fuelName, lore);
            } else {
                mn.fuel = ""; // not fuel we can time
                logUnreadFuel(fuelName, lore);
            }
            // whole fuels still waiting in the slot always last at least this long
            if (each != null && each != MinionFuel.INFINITE && mn.remainingAtRead != MinionFuel.INFINITE)
                mn.remainingAtRead = Math.max(mn.remainingAtRead, each * (count - 1L));
        }

        mn.alerted = old != null && old.alerted && mn.remaining(now) == 0;

        if (old == null || changed(old, mn, now)) {
            MinionStore.put(openKey, mn);
            dirty = true;
        }
    }

    private static int countInInventory(AbstractContainerScreen<?> cs, String name) {
        int n = 0;
        for (Slot s : cs.getMenu().slots)
            if (s.container instanceof Inventory && !s.getItem().isEmpty() && Text.name(s.getItem()).equals(name)) n += s.getItem().getCount();
        return n;
    }

    /** Hypixel's remaining-time wording isn't confirmed: write the fuel's tooltip to the log once so it can be fixed. */
    private static void logUnreadFuel(String name, List<String> lore) {
        if (unreadLogged.add(name + lore.hashCode()))
            SkyHubClient.LOGGER.info("[minion fuel] no time-left line found on '{}', estimating. Tooltip:\n    {}",
                    name, String.join("\n    ", lore));
    }

    private static boolean changed(Minion a, Minion b, long now) {
        return a.fuelForgotten || !a.name.equals(b.name) || !a.tier.equals(b.tier) || !a.fuel.equals(b.fuel) || a.fuelCount != b.fuelCount
                || a.alerted != b.alerted || Math.abs(a.remaining(now) - b.remaining(now)) > 60_000;
    }

    private static boolean isFuel(ItemStack stack) {
        if (stack.isEmpty()) return false;
        String n = Text.name(stack);
        if (MinionFuel.durationOf(n) != null) return true;
        return MinionFuel.parseRemaining(Text.lore(stack)) != null && !n.toLowerCase(Locale.ROOT).contains("minion");
    }

    private static void debugLog(AbstractContainerScreen<?> cs, Slot fuelSlot) {
        if (!feature.debug.get() && !vi.modid.core.Features.MOD_SETTINGS.debug.get()) return;
        StringBuilder b = new StringBuilder();
        for (Slot s : cs.getMenu().slots) {
            if (s.container instanceof Inventory || s.index % 9 > 1 || s.index >= 54 || s.getItem().isEmpty()) continue;
            b.append("\n  slot ").append(s.index).append(": '").append(Text.name(s.getItem())).append("' x")
                    .append(s.getItem().getCount());
        }
        if (fuelSlot != null && !fuelSlot.getItem().isEmpty())
            b.append("\n  fuel slot ").append(fuelSlot.index).append(" lore:\n    ")
                    .append(String.join("\n    ", Text.lore(fuelSlot.getItem())));
        String s = b.toString();
        if (s.equals(lastLog)) return;
        lastLog = s;
        Minion mn = MinionStore.get(openKey);
        SkyHubClient.LOGGER.info("[minion fuel] '{}' at {}{}\n  -> fuel '{}' x{} left {} (estimated {}, days-only {})",
                openTitle, openKey, s, mn == null ? "?" : mn.fuel, mn == null ? 0 : mn.fuelCount,
                mn == null ? "?" : left(mn, System.currentTimeMillis()), mn != null && mn.estimated, mn != null && mn.coarse);
    }

    // ------------------------------------------------------------------ alerts

    private static void checkAlerts(Minecraft mc) {
        long now = System.currentTimeMillis();
        List<Minion> out = new ArrayList<>();
        for (Minion m : MinionStore.all()) {
            if (!m.hasFuel() || m.infinite() || m.alerted || m.remaining(now) > 0) continue;
            m.alerted = true;
            out.add(m);
        }
        if (out.isEmpty()) return;
        MinionStore.save();
        if (feature.alert.get()) {
            if (out.size() == 1) {
                Minion m = out.get(0);
                Chat.say("§eYour §6" + m.name + " " + m.tier + "§e ran out of fuel §7(" + m.x + ", " + m.y + ", " + m.z + ")");
            } else {
                StringBuilder b = new StringBuilder();
                for (Minion m : out) { if (!b.isEmpty()) b.append("§e, "); b.append("§6").append(m.shortName()); }
                Chat.say("§e" + out.size() + " minions ran out of fuel: " + b);
            }
        }
        if (feature.sound.get()) {
            try {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.6f, 1.0f));
            } catch (RuntimeException ignored) {}
        }
    }

    // ------------------------------------------------------------------ tooltip + HUD

    private static void onTooltip(ItemStack stack, List<Component> lines) {
        if (openKey == null || openFuelSlot == null || stack.isEmpty() || openFuelSlot.getItem() != stack) return;
        Minion m = MinionStore.get(openKey);
        if (m == null || !m.hasFuel()) return;
        long now = System.currentTimeMillis();
        long left = m.remaining(now);
        lines.add(Component.empty());
        lines.add(Component.literal("Lodestone").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD));
        if (m.infinite()) {
            lines.add(Component.literal("Never runs out").withStyle(ChatFormatting.GREEN));
            return;
        }
        lines.add(Component.literal((m.fuelCount > 1 ? "All " + m.fuelCount + " fuel run out in: " : "Fuel runs out in: ")).withStyle(ChatFormatting.GRAY)
                .append(Component.literal(left(m, now)).withStyle(ChatFormatting.GOLD)));
        if (left > 0) {
            String when = WHEN.format(Instant.ofEpochMilli(now + left).atZone(ZoneId.systemDefault()));
            lines.add(Component.literal("Empty at: ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(when).withStyle(ChatFormatting.YELLOW)));
        }
        if (m.estimated) lines.add(Component.literal("(worked out from the stack size)").withStyle(ChatFormatting.DARK_GRAY));
        else if (m.coarse) lines.add(Component.literal("(Hypixel only shows days, so this is rough)").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static String left(Minion m, long now) {
        if (!m.fuelRead()) return "unknown"; // open it once to find out
        if (!m.hasFuel()) return "no fuel";
        if (m.infinite()) return "∞";
        long l = m.remaining(now);
        if (l <= 0) return "OUT";
        return (m.estimated || m.coarse ? "~" : "") + Text.duration(l);
    }

    private static ItemStack icon() {
        if (icon == null) icon = new ItemStack(Items.COAL);
        return icon;
    }

    private static HudWidget.Content panel(boolean preview) {
        Panel p = new Panel("Minion Fuel", ORANGE, icon());
        long now = System.currentTimeMillis();
        long warn = Math.round(feature.warnHours.get() * MinionFuel.HOUR);
        List<Minion> list = preview ? sample(now) : MinionStore.sorted(now);
        int max = (int) Math.round(feature.maxRows.get());
        int shown = 0, hidden = 0;
        for (Minion m : list) {
            long l = m.remaining(now);
            if (!m.hasFuel() && !feature.showEmpty.get()) continue;
            if (m.infinite() && !feature.showInfinite.get()) continue;
            if (feature.onlyLow.get() && (l >= warn || !m.fuelRead())) continue;
            if (shown >= max) { hidden++; continue; }
            shown++;
            String label = m.shortName() + (feature.showCoords.get() ? "  " + m.x + "," + m.y + "," + m.z : "");
            String mid = feature.showFuelName.get() && m.hasFuel() ? shorten(m.fuel) + (m.fuelCount > 1 ? " x" + m.fuelCount : "") : "";
            int color = !m.hasFuel() ? GRAY : m.infinite() ? GREEN : l <= 0 ? RED : l < warn ? GOLD : WHITE;
            p.line(label, LABEL, mid, GRAY, left(m, now), color);
        }
        if (hidden > 0) p.note("+" + hidden + " more", GRAY);
        if (p.isEmpty()) return null;
        return p.build();
    }

    private static String shorten(String s) { return s.length() <= 20 ? s : s.substring(0, 19) + "…"; }

    private static List<Minion> sample(long now) {
        List<Minion> l = new ArrayList<>();
        l.add(fake("Inferno Minion", "XI", "Inferno Hypergolic Gabagool", 5, 3 * MinionFuel.DAY + 4 * MinionFuel.HOUR, now));
        l.add(fake("Inferno Minion", "X", "Inferno Heavy Gabagool", 1, 2 * MinionFuel.HOUR, now));
        l.add(fake("Snow Minion", "XI", "", 0, 0, now));
        return l;
    }

    private static Minion fake(String name, String tier, String fuel, int count, long left, long now) {
        Minion m = new Minion();
        m.name = name; m.tier = tier; m.fuel = fuel; m.fuelCount = count; m.remainingAtRead = left; m.readAt = now;
        return m;
    }
}
