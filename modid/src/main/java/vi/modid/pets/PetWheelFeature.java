package vi.modid.pets;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Press a key for a wheel of the pets you use where you are. Picking one points it out in the Pets menu. */
public class PetWheelFeature extends Feature {
    public final Setting.Keybind key = add(new Setting.Keybind("open_key", "Open Wheel Key"));
    public Setting.Action edit;
    public final Setting.Action forget = add(new Setting.Action("forget", "Learned Pets", "Forget All",
            PetWheelStore::forgetPets).askFirst());

    public PetWheelFeature(Runnable openEditor) {
        super("pet_wheel", "Pet Wheel",
                "Your wheel key (R unless changed) shows the pets for this island. Picking one lights it up in the "
                        + "Pets menu for you to click. Press the key again for the normal Pets menu. "
                        + "Open /pets and look through every page first.",
                Category.ITEMS_PETS);
        edit = add(new Setting.Action("edit", "Edit Wheels", "Open", openEditor));
        setEnabled(true);
    }
}
