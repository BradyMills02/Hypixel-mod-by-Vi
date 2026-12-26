package vi.modid.hud;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import vi.modid.client.SkyHubClient;
import vi.modid.skyblock.SkyBlockLocation;

import java.util.ArrayList;
import java.util.List;

/** Draws every registered HudWidget at its saved position/scale. One HUD layer for the whole mod. */
public final class HudManager {
    private static final List<HudWidget> WIDGETS = new ArrayList<>();
    private static ModSettingsFeature settings;
    private static boolean interactiveFrame;
    private static double mouseX = -1, mouseY = -1, localX = -1, localY = -1;
    private static boolean swallowRelease;

    private HudManager() {}

    public static void init(ModSettingsFeature s) {
        settings = s;
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(SkyHubClient.MOD_ID, "hud"), HudManager::renderHud);

        // Interactive widgets are drawn on top of any inventory / chest screen, where they can be clicked.
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenEvents.afterExtract(screen).register((scr, g, mx, my, delta) -> renderInteractive(g, mx, my));
            ScreenMouseEvents.allowMouseClick(screen).register((scr, ev) -> {
                swallowRelease = click(ev.x(), ev.y(), ev.button());
                return !swallowRelease;
            });
            // the release too: with an item on the cursor, letting go would drop it into the slot under the panel
            ScreenMouseEvents.allowMouseRelease(screen).register((scr, ev) -> {
                boolean swallow = swallowRelease;
                swallowRelease = false;
                return !swallow;
            });
        });
    }

    /** True while widgets are being drawn on top of an open inventory (where their switches can be clicked). */
    public static boolean interactiveFrame() { return interactiveFrame; }

    /** True if the mouse is over this box of the panel being drawn (in the panel's own pixels). */
    public static boolean hovered(int x0, int y0, int x1, int y1) {
        return interactiveFrame && localX >= x0 && localX < x1 && localY >= y0 && localY < y1;
    }

    private static void renderInteractive(GuiGraphicsExtractor g, int mx, int my) {
        mouseX = mx;
        mouseY = my;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || vi.modid.client.PetWheelPassThrough.hides(mc.gui.screen())) return;
        interactiveFrame = true;
        try { renderSet(g, false, true, HudManager::showsHere); }
        finally { interactiveFrame = false; }
        g.nextStratum(); // alerts go over the menu, its items and the panels
        renderSet(g, false, false, w -> w.alert && showsHere(w));
    }

    private static final java.util.Map<HudWidget, vi.modid.core.Feature> OWNERS = new java.util.HashMap<>();

    /** True when the feature this panel belongs to is switched off, so it will not show in game. */
    static boolean featureOff(HudWidget wd) {
        vi.modid.core.Feature owner = OWNERS.computeIfAbsent(wd, w -> {
            for (vi.modid.core.Feature f : vi.modid.core.FeatureRegistry.all()) if (f.settings().contains(w.x)) return f;
            return null;
        });
        return owner != null && !owner.isEnabled();
    }

    /** A widget's declared Where tags against the island the tab list actually reports right
     * now -- the one real runtime gate on top of each widget's own `active` supplier, so a
     * widget tagged e.g. MINING only ever shows in the places it's tagged for, not everywhere
     * its feature happens to be enabled. Where.ANYWHERE always passes. When the tab list gives no
     * location at all, nothing is hidden: a panel in the wrong place beats one that never shows. */
    private static boolean showsHere(HudWidget wd) {
        if (Minecraft.getInstance().hasSingleplayerServer() && !FabricLoader.getInstance().isDevelopmentEnvironment()) return false;
        String island = SkyBlockLocation.island();
        return island.isEmpty() || wd.showsOn(island);
    }

    /** Routes a click on an open inventory to the widget under the mouse. True = handled (inventory doesn't see it). */
    private static boolean click(double mx, double my, int button) {
        if (vi.modid.client.PetWheelPassThrough.hides(Minecraft.getInstance().gui.screen())) return false;
        for (int i = WIDGETS.size() - 1; i >= 0; i--) {
            HudWidget w = WIDGETS.get(i);
            if (!w.interactive || w.lastContent == null || !w.active.getAsBoolean() || !showsHere(w)) continue;
            if (mx < w.bx || mx >= w.bx + w.bw || my < w.by || my >= w.by + w.bh) continue;
            if (w.lastContent.click((mx - w.bx) / w.drawScale, (my - w.by) / w.drawScale, button)) return true;
        }
        return false;
    }

    public static void register(HudWidget w) { WIDGETS.add(w); }
    public static List<HudWidget> widgets() { return WIDGETS; }

    /** Finds the panel whose X-position slider is this exact Setting object, so a settings-menu row for that
     * slider can offer a "Move" button straight into the HUD editor without every feature wiring one by hand. */
    public static HudWidget widgetForXSlider(vi.modid.core.Setting.Slider x) {
        for (HudWidget w : WIDGETS) if (w.x == x) return w;
        return null;
    }

    public static void resetAll() { for (HudWidget w : WIDGETS) w.resetToDefault(); }

    private static void renderHud(GuiGraphicsExtractor g, DeltaTracker dt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.gui.screen() instanceof HudEditorScreen) return; // editor draws its own copy
        // with an inventory open, interactive widgets and alerts are drawn later on top of it instead
        // peek mode: tracker panels (the interactive ones) stay hidden until you open an inventory
        boolean peek = settings != null && settings.peek.get();
        boolean menu = mc.gui.screen() instanceof AbstractContainerScreen<?>;
        boolean alertsLater = menu && !vi.modid.client.PetWheelPassThrough.hides(mc.gui.screen());
        renderSet(g, false, menu || peek ? Boolean.FALSE : null, w -> showsHere(w) && !(alertsLater && w.alert));
    }

    /** editing=true draws every widget (with sample data) and records bounds for dragging. */
    public static void renderAll(GuiGraphicsExtractor g, boolean editing) { renderSet(g, editing, null, w -> true); }

    /** Like renderAll, but only widgets that pass the filter are drawn (Edit HUD's Where / When filter). */
    public static void renderAll(GuiGraphicsExtractor g, boolean editing, java.util.function.Predicate<HudWidget> filter) {
        renderSet(g, editing, null, filter);
    }

    /** onlyInteractive: null = every widget, TRUE = only interactive ones, FALSE = only non-interactive ones. */
    private static void renderSet(GuiGraphicsExtractor g, boolean editing, Boolean onlyInteractive) {
        renderSet(g, editing, onlyInteractive, w -> true);
    }

    private static void renderSet(GuiGraphicsExtractor g, boolean editing, Boolean onlyInteractive,
                                  java.util.function.Predicate<HudWidget> filter) {
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        double global = settings == null ? 1.0 : settings.hudScale.get();
        for (HudWidget wd : WIDGETS) {
            if (!editing && !wd.active.getAsBoolean()) continue;
            if (onlyInteractive != null && wd.interactive != onlyInteractive) continue;
            if (!filter.test(wd)) continue;
            HudWidget.Content c = wd.content.apply(editing);
            wd.lastContent = c;
            if (c == null) continue;
            layout(wd, c, sw, sh, global);
            int px = wd.bx, py = wd.by;
            float s = wd.drawScale;

            localX = (mouseX - px) / s;
            localY = (mouseY - py) / s;
            g.pose().pushMatrix();
            g.pose().translate((float) px, (float) py);
            g.pose().scale(s, s);
            c.draw(g);
            g.pose().popMatrix();
        }
    }

    /** Works out a widget's screen bounds from its content, size and saved position. */
    private static void layout(HudWidget wd, HudWidget.Content c, int sw, int sh, double global) {
        float s = (float) (global * wd.scale.get());
        if (wd.alert) s = Math.min(s, Math.min((float) sw / Math.max(1, c.width()), (float) sh / Math.max(1, c.height())));
        int w = Math.max(1, Math.round(c.width() * s)), h = Math.max(1, Math.round(c.height() * s));
        int px = (int) Math.max(0, Math.round((sw - w) * wd.x.get() / 100.0));
        int py = (int) Math.max(0, Math.round((sh - h) * wd.y.get() / 100.0));
        wd.bx = px; wd.by = py; wd.bw = w; wd.bh = h; wd.drawScale = s;
    }

    /** How wide content can be, in its own pixels, before this widget at its chosen size is wider than the screen. */
    public static double room(HudWidget wd) {
        double global = settings == null ? 1.0 : settings.hudScale.get();
        return Minecraft.getInstance().getWindow().getGuiScaledWidth() / (global * wd.scale.get());
    }

    /** For the editor: updates a widget's sample bounds without drawing it. No sample content means zero size. */
    static void measure(HudWidget wd) {
        Minecraft mc = Minecraft.getInstance();
        HudWidget.Content c = wd.content.apply(true);
        if (c == null) { wd.bw = 0; wd.bh = 0; return; }
        layout(wd, c, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight(),
                settings == null ? 1.0 : settings.hudScale.get());
    }

    /** Moves a widget so its top-left corner is at (px,py) screen pixels. */
    static void moveTo(HudWidget wd, int px, int py) {
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        double freeX = Math.max(1, sw - wd.bw), freeY = Math.max(1, sh - wd.bh);
        wd.x.set(Math.max(0, Math.min(100, px * 100.0 / freeX)));
        wd.y.set(Math.max(0, Math.min(100, py * 100.0 / freeY)));
    }
}
