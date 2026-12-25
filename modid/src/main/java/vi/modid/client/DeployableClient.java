package vi.modid.client;

import com.mojang.authlib.properties.Property;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;
import vi.modid.alerts.Alerts;
import vi.modid.combat.DeployableFeature;
import vi.modid.combat.Deployables;
import vi.modid.combat.Deployables.Active;
import vi.modid.combat.Deployables.Kind;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.ChatFeed;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static vi.modid.hud.Panel.*;

/**
 * Finds your own deployable: you use the item, and the matching armour stand that then appears next to you is
 * yours. A totem needs no click, its Owner line says whose it is. Other players' deployables are never tracked,
 * and nothing is drawn in the world.
 */
public final class DeployableClient {
    private static final long CLAIM_MS = 4000, GONE_MS = 3000;
    /** Hypixel answers a failed use within this long. */
    private static final long FAIL_MS = 1000;
    /** A new deployable appears at most this far (sideways) from where you stood. */
    private static final double CLAIM_BLOCKS = 8;

    /** One of yours, and the armour stand it was last seen on. */
    private static final class Mine {
        final Active state;
        int stand;
        Vec3 pos;
        long missingSince;

        Mine(Active state, Entity stand) {
            this.state = state;
            this.stand = stand.getId();
            this.pos = stand.position();
        }
    }

    /** A deployable item you just used, waiting for its armour stand. */
    private record Pending(Kind kind, long at, Vec3 from, Set<Integer> before) {}

    private static DeployableFeature feature;
    private static final Map<Deployables.Type, Mine> mine = new java.util.EnumMap<>(Deployables.Type.class);
    private static final Set<String> logged = new HashSet<>();
    private static Pending pending;
    private static Object level;
    /** Armour stand of a totem we already said ran out: it can show "1s" a moment longer. */
    private static int expiredTotem = -1;
    private static int ticks;
    private static ItemStack icon;

    private DeployableClient() {}

    public static void register(DeployableFeature f) {
        feature = f;
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClientSide()) used(player, player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.isClientSide()) used(player, player.getItemInHand(hand));
            return InteractionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(DeployableClient::tick);
        ChatFeed.register((message, overlay) -> {
            // the use did nothing, so a stand appearing now is someone else's
            if (!overlay && pending != null && System.currentTimeMillis() - pending.at() < FAIL_MS
                    && Deployables.useFailed(Text.strip(message.getString()))) pending = null;
        });
        HudManager.register(new HudWidget("Deployable", f.x, f.y, f.scale,
                () -> f.isEnabled() && f.panel.get() && !mine.isEmpty(), DeployableClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.POPUP));
    }

    private static void used(Player player, ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (!feature.isEnabled() || player != mc.player || mc.level == null || stack.isEmpty()) return;
        Kind kind = Deployables.item(Text.name(stack));
        if (kind == null) return;
        long now = System.currentTimeMillis();
        if (pending != null && pending.kind() == kind && now - pending.at() < 500) return; // block and item use of one click
        Set<Integer> before = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ArmorStand stand && matches(stand, kind)) before.add(stand.getId());
        // clicked again while still waiting: a stand that appeared since the first click is still new
        if (pending != null && pending.kind() == kind && now - pending.at() < CLAIM_MS) before = pending.before();
        pending = new Pending(kind, now, player.position(), before);
        if (feature.debug.get()) {
            logged.clear();
            SkyHubClient.LOGGER.info("[deployable] used '{}' as {}", Text.name(stack), kind.name());
        }
    }

    private static void tick(Minecraft mc) {
        if (feature == null || ++ticks % 5 != 0) return;
        if (mc.level != level) { level = mc.level; mine.clear(); pending = null; logged.clear(); expiredTotem = -1; } // other lobby or island
        if (!feature.isEnabled() || mc.level == null || mc.player == null) { mine.clear(); pending = null; return; }
        long now = System.currentTimeMillis();
        if (pending != null) claim(mc, now);
        if (ticks % 20 == 0) findTotem(mc, now);

        Vec3 me = mc.player.position();
        boolean shaft = SkyBlockLocation.island().equalsIgnoreCase("Mineshaft");
        for (var it = mine.values().iterator(); it.hasNext(); ) {
            Mine m = it.next();
            Kind kind = m.state.kind;
            boolean wholeShaft = shaft && kind.coversMineshaft();
            follow(mc, m, now);
            double distance = me.distanceTo(m.pos);
            // gone while you stand right by it and time is left: picked up or replaced, so drop it quietly
            if (!wholeShaft && m.missingSince > 0 && now - m.missingSince > GONE_MS && m.state.left(now) > GONE_MS
                    && distance < Math.min(kind.range(), 30)) {
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[deployable] {} gone, {} ms early", kind.name(), m.state.left(now));
                it.remove();
                continue;
            }
            for (Deployables.Event event : m.state.tick(now, wholeShaft ? -1 : distance, (long) (feature.soonSeconds.get() * 1000))) {
                if (feature.debug.get()) SkyHubClient.LOGGER.info("[deployable] {} {} at {} blocks", kind.name(), event, Math.round(distance));
                switch (event) {
                    case SOON -> alert(feature.soonAlert.get(), kind.name() + " ends in " + seconds(m.state.left(now)), ORANGE);
                    case OUT_OF_RANGE -> alert(feature.rangeAlert.get(), "Out of range: " + kind.name(), RED);
                    case EXPIRED -> {
                        alert(feature.expiredAlert.get(), kind.name() + " ran out!", RED);
                        if (kind == Deployables.TOTEM) expiredTotem = m.stand;
                        it.remove();
                    }
                }
            }
        }
    }

    /** Reads the newest position and time off a deployable's armour stand. */
    private static void follow(Minecraft mc, Mine m, long now) {
        Entity e = mc.level.getEntity(m.stand);
        Kind kind = m.state.kind;
        // a totem's time and owner are on their own stands, findTotem refreshes those
        if (e instanceof ArmorStand stand && e.isAlive() && (kind == Deployables.TOTEM || matches(stand, kind))) {
            m.missingSince = 0;
            m.pos = e.position();
            Deployables.Stand read = Deployables.stand(name(stand));
            if (read != null) m.state.read(now, read.seconds());
        } else if (m.missingSince == 0) {
            m.missingSince = now;
        }
    }

    /** Takes the nearest new stand of the used kind as yours. */
    private static void claim(Minecraft mc, long now) {
        Pending p = pending;
        if (now - p.at() > CLAIM_MS) {
            if (feature.debug.get()) SkyHubClient.LOGGER.info("[deployable] no {} appeared (cooldown, no mana, or unknown text)", p.kind().name());
            pending = null;
            return;
        }
        ArmorStand best = null;
        double bestDistance = CLAIM_BLOCKS;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ArmorStand stand)) continue;
            double distance = Math.hypot(e.getX() - p.from().x, e.getZ() - p.from().z);
            if (distance > CLAIM_BLOCKS) continue;
            if (feature.debug.get()) logStand(stand);
            if (distance > bestDistance || p.before().contains(e.getId()) || !matches(stand, p.kind())) continue;
            best = stand;
            bestDistance = distance;
        }
        if (best == null) return;
        Deployables.Stand read = Deployables.stand(name(best));
        long end = read != null ? now + read.seconds() * 1000L : p.at() + p.kind().seconds() * 1000L;
        mine.put(p.kind().type(), new Mine(new Active(p.kind(), end), best));
        pending = null;
        if (feature.debug.get()) SkyHubClient.LOGGER.info("[deployable] yours: {}, {} left", p.kind().name(), seconds(end - now));
    }

    private static boolean matches(ArmorStand stand, Kind kind) {
        if (kind.type() == Deployables.Type.FLARE) return texture(stand).contains(kind.skin());
        Deployables.Stand read = Deployables.stand(name(stand));
        return read != null && read.kind() == kind && read.seconds() > 0;
    }

    /** A totem is three lines on top of each other: its name, "Remaining: ..." and "Owner: ...". */
    private static void findTotem(Minecraft mc, long now) {
        String me = mc.getUser().getName();
        List<ArmorStand> names = new ArrayList<>(), times = new ArrayList<>(), owners = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ArmorStand stand) || !stand.hasCustomName()) continue;
            String s = name(stand);
            if (s.contains(Deployables.TOTEM.name())) names.add(stand);
            if (Deployables.remaining(s) > 0) times.add(stand);
            if (s.startsWith("Owner: ")) {
                owners.add(stand);
                if (feature.debug.get() && logged.add("o" + s)) SkyHubClient.LOGGER.info("[deployable] totem line '{}'", s);
            }
        }
        for (ArmorStand name : names) {
            if (name.getId() == expiredTotem) continue;
            if (owners.stream().noneMatch(o -> o.distanceTo(name) < 2 && Deployables.ownedBy(name(o), me))) continue;
            for (ArmorStand time : times) {
                if (time.distanceTo(name) >= 2) continue;
                int left = Deployables.remaining(name(time));
                Mine m = mine.get(Deployables.Type.TOTEM);
                if (m == null) mine.put(Deployables.Type.TOTEM, new Mine(new Active(Deployables.TOTEM, now + left * 1000L), name));
                else {
                    m.stand = name.getId();
                    m.pos = name.position();
                    m.missingSince = 0;
                    m.state.read(now, left);
                }
                return;
            }
        }
    }

    private static String name(ArmorStand stand) {
        return stand.hasCustomName() ? Text.strip(stand.getCustomName().getString()) : "";
    }

    /** The decoded head texture of an armour stand, or "". */
    private static String texture(ArmorStand stand) {
        ResolvableProfile profile = stand.getItemBySlot(EquipmentSlot.HEAD).get(DataComponents.PROFILE);
        if (profile == null) return "";
        for (Property p : profile.partialProfile().properties().get("textures")) {
            try {
                return new String(Base64.getDecoder().decode(p.value()), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ignored) { /* not base64 */ }
        }
        return "";
    }

    /** Debug: every text and head seen next to you right after using a deployable, once each. */
    private static void logStand(ArmorStand stand) {
        String text = name(stand), skin = texture(stand);
        int at = skin.indexOf("/texture/");
        skin = at < 0 ? "" : skin.substring(at + 9).split("\"")[0];
        if (text.isEmpty() && skin.isEmpty()) return;
        if (logged.add(stand.getId() + "|" + text.replaceAll("\\d", "")))
            SkyHubClient.LOGGER.info("[deployable] stand '{}' head '{}'", text, skin);
    }

    private static void alert(boolean on, String text, int color) {
        if (!on) return;
        Alerts.show(text, color, false);
        if (feature.sound.get()) Alerts.ding(1.2f);
    }

    private static String seconds(long ms) {
        long s = (Math.max(0, ms) + 999) / 1000;
        return s >= 60 ? s / 60 + "m " + s % 60 + "s" : s + "s";
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.BEACON);
        Panel p = new Panel("Deployable", AQUA, icon);
        if (preview) {
            p.line("Plasmaflux", WHITE, "", WHITE, "42s", GREEN);
            p.line("Will-o'-wisp", WHITE, "Out of range", RED, "4m 10s", GREEN);
            return p.build();
        }
        long now = System.currentTimeMillis();
        for (Mine m : mine.values()) {
            long left = m.state.left(now);
            p.line(m.state.kind.name(), WHITE, m.state.away ? "Out of range" : "", RED,
                    seconds(left), left <= feature.soonSeconds.get() * 1000 ? ORANGE : GREEN);
        }
        return p.isEmpty() ? null : p.build();
    }
}
