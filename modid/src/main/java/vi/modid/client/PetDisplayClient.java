package vi.modid.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;
import vi.modid.pets.PetDisplayFeature;
import vi.modid.skyblock.TabList;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static vi.modid.hud.Panel.*;

/**
 * Tab list "Pet:" widget: first line "[Lvl 87] Golden Dragon", next line(s) XP progress like "1,234/5,678 XP (21.7%)"
 * or "MAX LEVEL". Also listens for "Your Golden Dragon leveled up to level 88!" in chat for the alert.
 */
public final class PetDisplayClient {
    private static final Pattern LEVEL = Pattern.compile("^\\[Lvl (\\d+)]\\s*(.+)$");
    private static final Pattern LEVEL_UP = Pattern.compile("^Your (.+?) leveled up to level (\\d+)!?$");

    private static PetDisplayFeature feature;
    private static int ticks;
    private static String pet = "", level = "", progress = "";
    private static String lastLog = "";
    private static ItemStack icon;

    private PetDisplayClient() {}

    public static void register(PetDisplayFeature f) {
        feature = f;
        ClientTickEvents.END_CLIENT_TICK.register(PetDisplayClient::tick);
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !feature.isEnabled() || !feature.alertLevel.get()) return;
            Matcher m = LEVEL_UP.matcher(vi.modid.skyblock.Text.strip(message.getString()));
            if (m.matches()) Alerts.show(m.group(1) + " is now level " + m.group(2) + "!", GREEN, true);
        });
        HudManager.register(new HudWidget("Active Pet", f.x, f.y, f.scale,
                () -> f.isEnabled() && !pet.isEmpty(), PetDisplayClient::panel)
                .where(HudWidget.Where.ANYWHERE).when(HudWidget.When.ALWAYS));
    }

    private static void tick(Minecraft mc) {
        if (feature == null || !feature.isEnabled() || mc.player == null) return;
        if (++ticks % 20 != 0) return;
        List<String> sec = TabList.section(TabList.lines(mc), "Pet", 3);
        if (feature.debug.get()) {
            String s = sec.toString();
            if (!s.equals(lastLog)) { lastLog = s; SkyHubClient.LOGGER.info("[pet display] {}", s); }
        }
        pet = ""; level = ""; progress = "";
        if (sec.isEmpty()) return;
        Matcher m = LEVEL.matcher(sec.get(0));
        if (m.matches()) { level = m.group(1); pet = m.group(2).trim(); }
        else pet = sec.get(0);
        if (pet.equalsIgnoreCase("None") || pet.equalsIgnoreCase("No pet selected")) { pet = ""; return; }
        if (sec.size() > 1) progress = sec.get(1);
    }

    private static HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.BONE);
        Panel p = new Panel("Pet", PURPLE, icon);
        String name = preview ? "Golden Dragon" : pet, lvl = preview ? "87" : level, prog = preview ? "1.2M/3.4M XP (35%)" : progress;
        p.line(name, WHITE, "", WHITE, lvl.isEmpty() ? "" : "Lvl " + lvl, GOLD);
        if (!prog.isEmpty()) p.note(prog, prog.toUpperCase().contains("MAX") ? GREEN : LABEL);
        return p.build();
    }
}
