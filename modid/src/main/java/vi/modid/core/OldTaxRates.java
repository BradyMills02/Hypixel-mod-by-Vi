package vi.modid.core;

import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Before 0.14.0 six trackers each had their own Bazaar tax. This finds the rate to carry over to the shared one. */
final class OldTaxRates {
    private static final double DEFAULT = 1.25;
    private static final List<String> TRACKERS = List.of("mining_profit", "glacite_tunnels", "fishing_tracker",
            "foraging_tracker", "minion_profit", "diana_tracker");

    private OldTaxRates() {}

    /** The changed rate most trackers agree on (the first one on a tie), or null if none was changed. */
    static Double find(JsonObject root) {
        Map<Double, Integer> votes = new LinkedHashMap<>();
        for (String id : TRACKERS) {
            try {
                double rate = root.getAsJsonObject(id).getAsJsonObject("settings").get("tax").getAsDouble();
                if (rate != DEFAULT) votes.merge(rate, 1, Integer::sum);
            } catch (RuntimeException ignored) {} // not saved, or not readable
        }
        Double best = null;
        for (var e : votes.entrySet()) if (best == null || e.getValue() > votes.get(best)) best = e.getKey();
        return best;
    }
}
