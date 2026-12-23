package vi.modid.chocolate;

import java.util.regex.Pattern;

/** Which chat lines can be a Chocolate Shop purchase. Plain Java, so it can be tried without the game. */
public final class ShopPurchase {
    private static final Pattern MINE = Pattern.compile("^You(?:'ve| have| successfully)? (?:bought|purchased) ");

    private ShopPurchase() {}

    /**
     * Only your own purchase line counts. Same idea as the non-drop rules in skyblock/ItemFeed: Bazaar, buy back,
     * auctions and trades are not the shop. Coin prices are not the shop either (it takes chocolate), and a colon
     * means someone is talking.
     */
    public static boolean matches(String plain) {
        String s = plain.trim();
        return MINE.matcher(s).find() && s.indexOf(':') < 0
                && !s.startsWith("You bought back") && !s.toLowerCase(java.util.Locale.ROOT).contains(" coin");
    }
}
