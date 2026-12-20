package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.calendar.CalendarFeature;
import vi.modid.calendar.SkyBlockCalendar;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.skyblock.SkyBlockLocation;
import vi.modid.skyblock.Text;

import java.util.HashSet;
import java.util.Set;

import static vi.modid.hud.Panel.*;

/** Draws the SkyBlock Calendar panel (only while you're on SkyBlock) and sends the optional reminders. */
public final class CalendarClient {
    private static CalendarFeature feature;
    private static final Set<String> reminded = new HashSet<>();
    private static int ticks;
    private static ItemStack icon;

    private CalendarClient() {}

    public static void register(CalendarFeature f) {
        feature = f;
        HudManager.register(new HudWidget("SkyBlock Calendar", f.x, f.y, f.scale,
                () -> f.isEnabled() && !SkyBlockLocation.island().isEmpty(), CalendarClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (++ticks % 20 != 0 || !feature.isEnabled() || !feature.remind.get() || mc.player == null) return;
            if (SkyBlockLocation.island().isEmpty()) return;
            long now = System.currentTimeMillis(), lead = (long) (feature.remindMin.get() * 60_000);
            for (SkyBlockCalendar.Occurrence o : SkyBlockCalendar.upcoming(now)) {
                if (!feature.shows(o.id()) || o.start() <= now || o.start() - now > lead) continue;
                if (reminded.add(o.id() + "@" + o.start())) Chat.say("§e" + o.name() + "§r starts in §b" + Text.duration(o.start() - now) + "§r.");
            }
            if (reminded.size() > 200) reminded.clear();
        });
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.CLOCK);
        long now = System.currentTimeMillis();
        Panel p = new Panel("SkyBlock Calendar", GOLD, icon);
        if (feature.showDate.get()) {
            p.note(SkyBlockCalendar.date(now).text(), LABEL);
            p.divider();
        }
        int shown = 0, max = (int) Math.round(feature.maxLines.get());
        for (SkyBlockCalendar.Occurrence o : SkyBlockCalendar.upcoming(now)) {
            if (shown >= max) break;
            if (!feature.shows(o.id())) continue;
            if (o.active(now)) p.line(o.name(), WHITE, "", WHITE, "now, " + Text.duration(o.end() - now) + " left", GREEN);
            else p.line(o.name(), LABEL, "", WHITE, "in " + Text.duration(o.start() - now), o.start() - now < 10 * 60_000 ? ORANGE : WHITE);
            shown++;
        }
        if (p.isEmpty()) return null;
        return p.build();
    }
}
