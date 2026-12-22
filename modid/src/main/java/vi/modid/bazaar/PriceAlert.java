package vi.modid.bazaar;

/** One saved alert. */
public final class PriceAlert {
    /** Bazaar product id. */
    public final String id;
    /** true: watch the instant-buy price (cheapest sell offer). false: instant-sell (best buy order). */
    public final boolean instantBuy;
    /** true: fire at or above the target. false: at or below. */
    public final boolean above;
    public final double target;
    public boolean enabled = true;
    /** False after firing, until the condition has been false again. */
    public boolean armed = true;

    public PriceAlert(String id, boolean instantBuy, boolean above, double target) {
        this.id = id;
        this.instantBuy = instantBuy;
        this.above = above;
        this.target = target;
    }

    public String condition() {
        return (instantBuy ? "Instant-buy " : "Instant-sell ") + (above ? "at or above " : "at or below ")
                + AlertLogic.formatPrice(target);
    }
}
