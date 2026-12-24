package vi.modid.pets;

import vi.modid.core.Category;
import vi.modid.core.Feature;
import vi.modid.core.Setting;

/** Press a key for a wheel of the pets you use where you are. Picking one points it out in the Pets menu. */
public class PetWheelFeature extends Feature {
    public final Setting.Keybind key = add(new Setting.Keybind("open_key", "Open Wheel Key"));
    public final Setting.Bool equipFromWheel = add(new Setting.Bool("equip_from_wheel",
            "Equip From The Wheel (Hypixel may ban this)", false));
    public Setting.Action edit;
    public final Setting.Action forget = add(new Setting.Action("forget", "Learned Pets", "Forget All",
            PetWheelStore::forgetPets));

    public PetWheelFeature(Runnable openEditor) {
        super("pet_wheel", "Pet Wheel",
                "Press R for a wheel of pets for the island you are on. Pick one and it is lit up in your Pets menu "
                        + "for you to click. Press R again for the normal Pets menu. \"Equip From The Wheel\" instead passes your click to the pet; Hypixel does not say that is allowed, so turning it on is at your own risk. Open /pets once (every page) so it learns your pets.",
                Category.ITEMS_PETS);
        edit = add(new Setting.Action("edit", "Edit Wheels", "Open", openEditor));
        setEnabled(true);
    }
}
