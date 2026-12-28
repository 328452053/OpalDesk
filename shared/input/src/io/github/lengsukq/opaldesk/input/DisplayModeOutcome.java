package io.github.lengsukq.opaldesk.input;

/** Extended TX_SET_EXTERNAL_DISPLAY_MODE reply. The legacy boolean is still sent first. */
public final class DisplayModeOutcome {
    public static final int REJECTED = 0;
    public static final int PHYSICAL_CONFIRMED = 1;
    public static final int LOGICAL_SIZE = 2;
    public static final int SETTINGS_APPLIED = 3;
    public static final int UNCONFIRMED = 4;

    // Includes 59.94/60, but never accepts a neighboring timing such as 30 instead of 60.
    public static boolean supportsRequestedRate(float requested, float actual) {
        return requested == 0f || (requested > 0f && Math.abs(requested - actual) <= .15f);
    }

    public static final int QUERY_CONNECTION = 0;
    public static final int KEEP_PREVIEW = 1;
    public static final int REVERT_PREVIEW = 2;
    public static final int PREVIEW_SECONDS = 15;

    private DisplayModeOutcome() {}

    public static boolean applied(int outcome) {
        return outcome == PHYSICAL_CONFIRMED || outcome == LOGICAL_SIZE || outcome == SETTINGS_APPLIED;
    }
}
