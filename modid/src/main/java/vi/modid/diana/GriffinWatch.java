package vi.modid.diana;

/**
 * Decides whether Diana things may show, from the pet you have out. Diana needs a Griffin, but swapping to another pet
 * for a fight is normal, so things stay for a while after the Griffin goes away. No Minecraft classes here.
 */
public final class GriffinWatch {
    private Boolean griffin; // null while the pet isn't known
    private long lastDiana;  // when a Griffin was last out or you were surely doing Diana, 0 = not yet

    /** The pet you have out now, "" for none. */
    public void pet(String name, long now) {
        if (Boolean.TRUE.equals(griffin)) lastDiana = now; // it was out until now
        griffin = name.matches("(?i).*\\bgriffin\\b.*");
        if (griffin) lastDiana = now;
    }

    /** You dug a burrow, or are fighting a mob you dug up. */
    public void doingDiana(long now) { lastDiana = now; }

    /** Another profile or a new login: your pet may be a different one. */
    public void forget() { griffin = null; lastDiana = 0; }

    public boolean known() { return griffin != null; }

    public boolean shows(long now, long keepMs) {
        return griffin == null || griffin || lastDiana != 0 && now - lastDiana < keepMs;
    }
}
