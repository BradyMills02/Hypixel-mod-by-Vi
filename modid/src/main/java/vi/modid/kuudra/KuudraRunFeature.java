package vi.modid.kuudra;

import vi.modid.core.Profiles;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vi.modid.alerts.Alerts;
import vi.modid.client.Chat;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;
import vi.modid.hud.HudManager;
import vi.modid.hud.HudWidget;
import vi.modid.hud.Panel;


import static vi.modid.hud.Panel.*;

/**
 * Kuudra Run: a panel with the run clock, each phase against your best for that tier and what to do now, a summary
 * in your own chat when the run ends, and a reminder if the reward chest is still closed. Display only.
 */
public class KuudraRunFeature extends Feature {
    public final Setting.Bool showBest = add(new Setting.Bool("show_best", "Show Best Time Next To Each Phase", true));
    public final Setting.Bool endChat = add(new Setting.Bool("end_chat", "Chat Summary When The Run Ends", true));
    public final Setting.Bool chestReminder = add(new Setting.Bool("chest_reminder", "Remind Me To Open The Reward Chest", true));
    public final Setting.Bool hideAfter = add(new Setting.Bool("hide_after", "Hide Panel Outside Kuudra", true));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Kuudra Game Lines, Never Player Chat (debug)", false));
    public final Setting.Action history = add(new Setting.Action("history", "Run History", "Open", this::openHistory));
    public final Setting.Action reset = add(new Setting.Action("reset", "Best Times & Run History (every tier)", "Reset", this::resetAll).askFirst());
    private final Setting.Group layout = add(new Setting.Group("layout", "Panel Position & Size"));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 0, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 30, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    private final KuudraRunStore store = new KuudraRunStore();
    private ItemStack icon;
    private long lastRunEnd;

    public KuudraRunFeature() {
        super("kuudra_phases", "Kuudra Run",
                "Run clock with each phase next to your best for that tier, what to do now, a summary when the run "
                        + "ends and a reminder to open your chest.", Category.COMBAT, "Kuudra");
    }

    private <S extends Setting<?>> S inLayout(S s) {
        s.setGroup(layout);
        return add(s);
    }

    public void init() {
        Profiles.store(store::save, () -> store.load(Profiles.file("skyhub_kuudra.json")));
    }

    /** Hooks the panel, the end of run message and the chest reminder to the run reader. */
    public void register() {
        KuudraRun.setDebug(debug::get);
        KuudraRun.onResult(this::runOver);
        KuudraRun.onChestReminder(() -> {
            if (isEnabled() && chestReminder.get()) Alerts.show("Open your Kuudra reward chest!", ORANGE, true);
        });
        HudManager.register(new HudWidget("Kuudra Run", x, y, scale, this::visible, this::panel)
                .where(HudWidget.Where.ANYWHERE));
    }

    private void openHistory() { KuudraRunsScreen.open(store); }

    private void resetAll() { store.clear(); }

    private void runOver(KuudraLogic.Result r) {
        if (!isEnabled()) return;
        KuudraRunStore.Summary s = store.add(r, System.currentTimeMillis());
        if (r.outcome() == KuudraLogic.Outcome.LEFT) return;
        lastRunEnd = System.currentTimeMillis();
        if (!endChat.get()) return;

        String name = (r.tier().equals("?") ? "" : r.tier() + " ") + "Kuudra";
        if (r.outcome() == KuudraLogic.Outcome.FAILED) {
            Chat.say("§c" + name + " failed" + (r.ms() > 0 ? "§r after §b" + KuudraLogic.time(r.ms()) : ""));
            return;
        }
        StringBuilder b = new StringBuilder("§6").append(name).append("§r done");
        if (r.ms() == 0) {
            b.append(" §7(start not seen, so no time)");
        } else {
            b.append(" in §b").append(KuudraLogic.time(r.ms())).append("§r");
            if (r.tier().equals("?")) b.append(" §7(tier not seen, best not changed)");
            else if (s.newBest() && s.previousBestMs() > 0) b.append(" §a(new best! was ").append(KuudraLogic.time(s.previousBestMs())).append(")");
            else if (s.newBest()) b.append(" §a(first recorded run)");
            else b.append(" §7(best ").append(KuudraLogic.time(s.bestMs())).append(")");
            if (s.averageMs() > 0) b.append(" §7average ").append(KuudraLogic.time(s.averageMs()));
        }
        Chat.say(b.toString());
        if (s.lostMs() >= 100) {
            Chat.say("§7Most time lost: §e" + s.slowPhase() + "§7, " + KuudraLogic.time(s.lostMs()) + " slower than your best");
        }
    }

    private boolean visible() {
        if (!isEnabled()) return false;
        long now = System.currentTimeMillis();
        if (KuudraRun.logic().inHollow(now)) return true;
        return !hideAfter.get() && lastRunEnd > 0 && now - lastRunEnd < 300_000;
    }

    private HudWidget.Content panel(boolean preview) {
        if (icon == null) icon = new ItemStack(Items.MAGMA_CREAM);
        Panel p = new Panel("Kuudra Run", ORANGE, icon);
        if (preview) {
            p.tag("Infernal", null).tag("2:41.3", WHITE, null);
            p.note("Destroy a pod inside Kuudra", GOLD);
            p.line("Supplies", LABEL, "0:28.4", WHITE, "0:26.1", GRAY);
            p.line("Build", LABEL, "0:16.0", GREEN, "0:17.2", GRAY);
            p.line("Eaten", LABEL, "0:05.1", WHITE, "0:04.8", GRAY);
            p.line("Stun", LABEL, "0:02.2", GOLD, "0:03.0", GRAY);
            p.divider();
            p.line("Runs", LABEL, "14", WHITE, "avg 1:52.0", GRAY);
            return p.build();
        }
        long now = System.currentTimeMillis();
        KuudraLogic run = KuudraRun.logic();
        KuudraLogic.Result last = run.last();
        boolean shown = run.hasRun();
        // outside the Hollow the last finished run is shown from its saved result
        boolean old = !shown && !run.inHollow(now) && last != null;
        String tier = old ? last.tier() : run.tier();
        if (!tier.equals("?")) p.tag(tier, null);

        if (shown) {
            if (run.startSeen()) p.tag(KuudraLogic.time(run.totalMs(now)), WHITE, null);
            else p.tag("joined late", null);
            if (run.active()) p.note(run.goal(), GOLD);
            if (run.active() && run.phase() == KuudraLogic.SUPPLIES) p.line("Supplies got", LABEL, run.supplies() + "/6", AQUA, "", GRAY);
        } else if (old && last.ms() > 0) {
            p.tag(KuudraLogic.time(last.ms()), WHITE, null);
        }

        for (int i = 0; i < KuudraLogic.PHASES.length; i++) {
            long len = shown ? run.phaseMs(i, now) : old ? last.phaseMs()[i] : 0;
            long best = store.best(tier, KuudraLogic.PHASES[i]);
            // a part not reached yet is listed only if you have done it on this tier before
            if (len == 0 && (best == 0 || !showBest.get())) continue;
            int color = len == 0 ? GRAY : shown && run.active() && i == run.phase() ? GOLD
                    : best > 0 && len <= best ? GREEN : WHITE;
            p.line(KuudraLogic.PHASES[i], LABEL, len == 0 ? "-" : KuudraLogic.time(len), color,
                    showBest.get() && best > 0 ? KuudraLogic.time(best) : "", GRAY);
        }

        KuudraRunStore.Tier t = store.tier(tier);
        if (t != null && t.done > 0) {
            p.divider();
            p.line("Runs", LABEL, String.valueOf(t.done), WHITE, t.timed > 0 ? "avg " + KuudraLogic.time(t.average()) : "", GRAY);
            if (t.bestMs > 0) p.line("Best run", LABEL, "", WHITE, KuudraLogic.time(t.bestMs), GREEN);
        }
        if (!shown && !old) p.note("Waiting for the run to start...", GRAY);
        return p.build();
    }
}
