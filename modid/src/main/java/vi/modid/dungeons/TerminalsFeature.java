package vi.modid.dungeons;

import vi.modid.core.Setting;

/** F7 / M7 Goldor phase: terminals, levers and devices per section, who did what, and the section timer. */
public class TerminalsFeature extends DungeonFeature {
    public final Setting.Bool sectionChat = add(new Setting.Bool("section_chat", "Chat Line With Each Section's Time", true));
    public final Setting.Bool gateAlert = add(new Setting.Bool("gate_alert", "Alert When The Gate Is Destroyed", false));
    public final Setting.Slider x = inLayout(new Setting.Slider("x", "Panel X (%)", 100, 0, 100, 1));
    public final Setting.Slider y = inLayout(new Setting.Slider("y", "Panel Y (%)", 20, 0, 100, 1));
    public final Setting.Slider scale = inLayout(new Setting.Slider("scale", "Panel Size", 1.0, 0.5, 3.0, 0.1));

    public TerminalsFeature() {
        super("f7_terminals", "F7 / M7 Terminals (beta)",
                "During Goldor: progress of each section (terminals, levers, devices), time per section, "
                        + "and how many terminals each teammate did. Reads the 'activated a terminal! (3/7)' lines.", "Boss");
    }
}
