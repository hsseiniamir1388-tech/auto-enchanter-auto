package dev.gxlg.autoenchanter;

/**
 * All the waiting times in one place (20 ticks = 1 second). Lower = faster, but if the server lags or an
 * anti-cheat complains, raise them. XP_LOOKAHEAD_OPS = 1 uses the least XP (refill before every combine)
 * but runs the lever the most; 3 refills once per armor piece: fewer lever rounds but about 2x the XP.
 */
public final class Tuning {
    private Tuning() {}

    private static final java.util.concurrent.ThreadLocalRandom RNG = java.util.concurrent.ThreadLocalRandom.current();

    /** A wait that is a little different every time (about -25% to +45%), so it does not look like a clock. */
    public static int jit(int base) {
        return Math.max(1, base + (int) Math.round(base * (java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 0.7 - 0.25)));
    }

    private static double drift = 0;

    /** Roughly the same average as jit(), but the tempo wanders in short runs (quick streaks, then easing off). */
    public static int cadence(int base) {
        drift += (RNG.nextDouble() - 0.5) * 0.9 - drift * 0.35;
        double v = Math.max(-0.35, Math.min(0.7, drift + (RNG.nextDouble() * 0.5 - 0.2)));
        return Math.max(1, (int) Math.round(base * (1.0 + v)));
    }

    // pace: aim for about this many milliseconds per armor piece (108 pieces x 10500 ms = about 19 minutes).
    // If the mod is ahead of that, it rests a little between pieces; if it is behind, it never rests.
    public static final int TARGET_MS_PER_PIECE = 7000;
    public static final int MAX_PACE_PAUSE_MS = 4000;

    // anvil
    public static final int ANVIL_STEP_TICKS = 2;       // between two clicks (was 5)
    public static final int ANVIL_AFTER_OP_TICKS = 4;   // pause after taking a result (was 10)
    public static final int AFTER_PIECE_DELAY = 6;      // before the next armor piece is started (was 15)
    public static final int AFTER_SHULK_DELAY = 6;      // after the anvil is open again (was 12)

    // shulker boxes
    public static final int SHULK_OPEN_WAIT = 4;        // after a box opens, before the first click (was 8)
    public static final int SHULK_CLICK_TICKS = 2;      // between two shift-clicks (was 4)

    // XP lever
    public static final int LEVER_RETRY_TICKS = 16;     // wait for the server before clicking again
    public static final int BOTTLE_THROW_TICKS = 5;     // between two Bottles o' Enchanting (about a quarter second)
    public static final int XP_LOOKAHEAD_OPS = 2;
    public static final int XP_MAX_LEVEL = 50;
    public static final int XP_CLOSE_TICKS = 3;         // was 8
    public static final int XP_SETTLE_TICKS = 5;        // after the lever, before counting orbs (was 10)
    public static final int XP_ORB_RADIUS = 8;          // orbs fly to the player from about this far
}
