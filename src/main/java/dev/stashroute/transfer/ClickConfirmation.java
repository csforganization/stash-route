package dev.stashroute.transfer;

import java.util.Objects;
import java.util.function.BiPredicate;

/** Evidence for exactly one sent PICKUP, independent of Minecraft or local prediction. */
final class ClickConfirmation<T> {
    enum Outcome { WAITING, CONFIRMED, CONFIRMED_AND_STOP, REJECTED }

    // AbstractContainerMenu.incrementStateId() in 26.2 wraps at 15 bits.
    static final int STATE_MASK = 32767;
    private final int expectedSlot;
    private final int expectedState;
    private final T slotValue;
    private final T cursorValue;
    private final BiPredicate<T, T> same;
    private boolean sawSlot;
    private boolean sawCursor;
    private boolean rejected;
    private boolean stopAfterConfirmation;

    ClickConfirmation(int slot, int sentState, T expectedSlotValue, T expectedCursorValue, BiPredicate<T, T> same) {
        if (slot < 0 || !validState(sentState)) {
            throw new IllegalArgumentException("invalid menu slot or state");
        }
        this.expectedSlot = slot;
        this.expectedState = (sentState + 1) & STATE_MASK;
        this.slotValue = Objects.requireNonNull(expectedSlotValue);
        this.cursorValue = Objects.requireNonNull(expectedCursorValue);
        this.same = Objects.requireNonNull(same);
    }

    static boolean validState(int state) {
        return state >= 0 && state <= STATE_MASK;
    }

    Outcome slot(int state, int slot, T rawValue) {
        if (rejected || state != expectedState || slot != expectedSlot || sawSlot || !same.test(slotValue, rawValue)) {
            return reject();
        }
        sawSlot = true;
        return outcome();
    }

    Outcome cursor(T rawValue) {
        // In 26.2 broadcastChanges sends the slot(s) first, then the stateless cursor.
        // An earlier cursor has no menu/state anchor and cannot be attributed to this click.
        if (rejected || !sawSlot || sawCursor || !same.test(cursorValue, rawValue)) {
            return reject();
        }
        sawCursor = true;
        return outcome();
    }

    Outcome content(int state, T rawSlotValue, T rawCursorValue) {
        // A full snapshot may supply both values at once, but cannot be mixed with a slot delta.
        if (rejected || sawSlot || sawCursor || state != expectedState || !same.test(slotValue, rawSlotValue)
                || !same.test(cursorValue, rawCursorValue)) {
            return reject();
        }
        sawSlot = sawCursor = true;
        return outcome();
    }

    /** A stop cannot create evidence; it only prevents continuation after an already-sent click. */
    void stop() {
        stopAfterConfirmation = true;
    }

    private Outcome reject() {
        rejected = true;
        return Outcome.REJECTED;
    }

    private Outcome outcome() {
        if (!sawSlot || !sawCursor) return Outcome.WAITING;
        return stopAfterConfirmation ? Outcome.CONFIRMED_AND_STOP : Outcome.CONFIRMED;
    }
}
