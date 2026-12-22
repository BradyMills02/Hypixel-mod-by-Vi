package vi.modid.bazaar;

import vi.modid.client.BazaarAlertClient;
import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Tells you when a Bazaar price reaches the number you asked for. Display and sound only, never places orders. */
public class BazaarAlertFeature extends Feature {
    public final Setting.Action addAlert = add(new Setting.Action("add_alert", "Add Alert", "Add",
            BazaarAlertClient::openPicker));
    public final Setting.Action myAlerts = add(new Setting.Action("my_alerts", "My Alerts", "Open",
            BazaarAlertClient::openList));
    public final Setting.Bool sound = add(new Setting.Bool("sound", "Play A Sound", true));
    public final Setting.Slider remindEvery = add(new Setting.Slider("remind_seconds", "Remind Every (seconds)",
            60, 10, 600, 10));
    public final Setting.Bool debug = add(new Setting.Bool("debug", "Log Price Checks (debug)", false));

    public BazaarAlertFeature() {
        super("bazaar_alerts", "Bazaar Price Alerts",
                "Pick any Bazaar item, set a price and get a big alert when it gets there. "
                        + "It keeps reminding you until you press Dismiss.", Category.ITEMS_PETS);
    }
}
