package vi.modid.lodestone.inferno;

/** One minion slot's data -- ported shape from Lodestone Profit Tracker's InfernoMinionGroup. */
public final class InfernoMinionGroup {
	public int count;
	public int tierIndex; // 0-10 (Tier I-XI)
	public InfernoFuel fuel = InfernoFuel.NONE;
	public boolean mithril;
	public Slot2Upgrade slot2 = Slot2Upgrade.NONE;
	public boolean compactor = true;
	public boolean craftFuel = true;
	public boolean capsaicin;
	public long fuelExpiresAtMillis = -1;
}
