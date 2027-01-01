package dev.stashroute.client;

/** Accepts one key press until the physical key has been released. */
final class BatchCancelPressGate {
    private boolean held;

    boolean accept(boolean active, boolean down, boolean pressed) {
        // A complete tap between two ticks has a click but no down state.
        boolean trigger = active && pressed && !(down && held);
        held = down;
        return trigger;
    }
}
