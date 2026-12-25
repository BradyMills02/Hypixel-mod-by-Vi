package vi.modid.tracker;

import java.util.ArrayList;
import java.util.List;

/** Holds chest and reroll bookings back until prices have loaded, so nothing is booked as worth 0. Plain Java. */
public final class WhenPriced {
    /** Once the Bazaar is in, auction prices get this long before booking without them. */
    static final long AUCTION_WAIT_MS = 30_000;

    private record Waiting(long since, Runnable booking) {}

    private final List<Waiting> waiting = new ArrayList<>();

    public boolean isEmpty() { return waiting.isEmpty(); }

    public void add(long now, Runnable booking) { waiting.add(new Waiting(now, booking)); }

    /** Call after adding and every tick: runs what can be priced now, oldest first. */
    public void run(boolean bazaarLoaded, boolean auctionsLoaded, long now) {
        while (bazaarLoaded && !waiting.isEmpty() && (auctionsLoaded || now - waiting.get(0).since() >= AUCTION_WAIT_MS)) {
            waiting.remove(0).booking().run();
        }
    }
}
