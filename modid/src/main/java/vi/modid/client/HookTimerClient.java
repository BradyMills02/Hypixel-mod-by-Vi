package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import vi.modid.fishing.HookTimerFeature;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.Text;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Hook and bobber timer. Every new bobber entity is a cast. Hypixel puts a floating name (an invisible armor stand)
 * just above the bobber: a countdown like "1.5" while you wait, then "!!!" when a fish bites. We read that name
 * and show it in a HUD panel. Nothing here clicks or reels in.
 */
public final class HookTimerClient {
    /**
     * Countdown ("2.5", "0.3") or bite marker ("!!!"). A whole number only counts in yellow bold, as other floating
     * tags show plain numbers. Unconfirmed wording: the debug toggle logs what's really there.
     */
    private static final Pattern DECIMAL = Pattern.compile("^\\d{1,2}\\.\\d$");
    private static final Pattern WHOLE = Pattern.compile("^\\d{1,2}$");
    private static final int YELLOW = 0xFFFF55;
    private static final Pattern BITE = Pattern.compile("^!{2,3}$");
    private static final double NEAR_XZ = 1.0, ABOVE_MIN = -0.5, ABOVE_MAX = 3.0;

    private static HookTimerFeature feature;
    private static int lastHookId = -1;
    private static long castAt;
    private static String hookText = "";
    private static boolean biting;
    private static String lastLogged = "";
    private static ItemStack rodIcon;

    private HookTimerClient() {}

    public static void register(HookTimerFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(HookTimerClient::tick);
        HudManager.register(new HudWidget("Hook & Bobber Timer", f.x, f.y, f.scale,
                () -> f.isEnabled() && lastHookId != -1, HookTimerClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.FISHING));
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null || mc.level == null) { reset(); return; }
        FishingHook hook = mc.player.fishing;
        if (hook == null || !FishingClient.isRod(mc.player.getMainHandItem())) { reset(); return; }

        long now = System.currentTimeMillis();
        if (hook.getId() != lastHookId) {
            lastHookId = hook.getId();
            castAt = now;
            hookText = "";
            biting = false;
        }

        String found = readHookName(mc, hook);
        boolean nowBiting = found != null && BITE.matcher(found).matches();
        if (nowBiting && !biting && feature.sound.get()) {
            try {
                mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.6f,
                        (float) (double) feature.volume.get()));
            } catch (RuntimeException ignored) {}
        }
        biting = nowBiting;
        hookText = found == null ? "" : found;
    }

    private static void reset() {
        lastHookId = -1;
        hookText = "";
        biting = false;
    }

    /** The countdown or "!!!" floating just above this bobber, or null if there isn't one. */
    private static String readHookName(Minecraft mc, FishingHook hook) {
        Vec3 h = hook.position();
        String match = null;
        double best = Double.MAX_VALUE;
        StringBuilder seen = feature.debug.get() ? new StringBuilder() : null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == hook || e == mc.player) continue;
            Vec3 p = e.position();
            double dy = p.y - h.y;
            if (Math.abs(p.x - h.x) > NEAR_XZ || Math.abs(p.z - h.z) > NEAR_XZ || dy < ABOVE_MIN || dy > ABOVE_MAX) continue;
            String name;
            Component tag;
            try {
                tag = e.getCustomName();
                if (tag == null) continue;
                name = Text.strip(tag.getString());
            } catch (RuntimeException ex) { continue; }
            if (name.isEmpty()) continue;
            boolean yellowBold = WHOLE.matcher(name).matches() && yellowBold(tag);
            if (seen != null) seen.append('\'').append(name).append(yellowBold ? "' (yellow bold) " : "' ");
            if (!yellowBold && !DECIMAL.matcher(name).matches() && !BITE.matcher(name).matches()) continue;
            double distance = p.distanceToSqr(h);
            if (distance < best) { best = distance; match = name; }
        }
        if (seen != null) {
            String s = seen.toString().trim();
            if (!s.equals(lastLogged)) {
                lastLogged = s;
                if (!s.isEmpty()) SkyHubClient.LOGGER.info("[hook timer] names above bobber: {} -> {}", s, match);
            }
        }
        return match;
    }

    /** True if the tag's first digit is yellow and bold, whether that comes from its style or from § codes in the text. */
    static boolean yellowBold(Component tag) {
        return tag.visit((style, part) -> {
            boolean styleYellow = style.getColor() != null && style.getColor().getValue() == YELLOW;
            boolean yellow = styleYellow, bold = style.isBold();
            for (int i = 0; i < part.length(); i++) {
                char c = part.charAt(i);
                if (c == '§' && i + 1 < part.length()) {
                    char code = Character.toLowerCase(part.charAt(++i));
                    if (code == 'l') bold = true;
                    else if (code == 'r') { yellow = styleYellow; bold = style.isBold(); }
                    else if (Character.digit(code, 16) >= 0) { yellow = code == 'e'; bold = false; }
                } else if (Character.isDigit(c)) {
                    return Optional.of(yellow && bold);
                }
            }
            return Optional.empty();
        }, Style.EMPTY).orElse(false);
    }

    private static ItemStack rod() {
        if (rodIcon == null) rodIcon = new ItemStack(Items.FISHING_ROD);
        return rodIcon;
    }

    private static HudWidget.Content panel(boolean preview) {
        Panel p = new Panel("Hook Timer", BLUE, rod());
        double secs = preview ? 12.4 : (System.currentTimeMillis() - castAt) / 1000.0;
        String text = preview ? "!!!" : hookText;
        boolean bite = preview || biting;

        if (feature.showBobber.get()) {
            int c = secs >= feature.warnAfter.get() ? RED : WHITE;
            p.line("Bobber", LABEL, "", WHITE, String.format(Locale.ROOT, "%.1fs", secs), c);
        }
        if (feature.showHook.get()) {
            if (bite) p.line("Fish", LABEL, "", WHITE, "!!! Reel in", GREEN);
            else if (!text.isEmpty()) p.line("Fish", LABEL, "", WHITE, text + "s", GOLD);
            else p.line("Fish", LABEL, "", WHITE, "waiting", GRAY);
        }
        if (p.isEmpty()) return null;
        return p.build();
    }
}
