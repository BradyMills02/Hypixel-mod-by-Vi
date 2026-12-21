package vi.modid.lodestone.inferno;

/** Ported verbatim from Lodestone Profit Tracker: raw multiplier constants from the source Electron calculator's data.js FUEL table. */
public enum InfernoFuel {
	NONE(0, null),
	RARE(10, "FUEL_GABAGOOL"),
	EPIC(15, "HEAVY_GABAGOOL"),
	LEGENDARY(20, "HYPERGOLIC_GABAGOOL");

	public final int mult;
	public final String bazaarId;

	InfernoFuel(int mult, String bazaarId) {
		this.mult = mult;
		this.bazaarId = bazaarId;
	}
}
