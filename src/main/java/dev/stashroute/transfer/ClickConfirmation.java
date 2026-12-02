package dev.stashroute.transfer;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.IntFunction;

/** Server evidence for one dispatched menu action; local prediction is never evidence. */
final class ClickConfirmation<T> {
    enum Outcome { WAITING, CONFIRMED, CONFIRMED_AND_STOP, REJECTED }

    // AbstractContainerMenu.incrementStateId() in 26.2 wraps at 15 bits.
    static final int STATE_MASK = 32767;
    private final int sentState;
    private final Map<Integer, T> changes;
    private final List<Integer> slots;
    private final T cursorValue;
    private final boolean cursorChanges;
    private final BiPredicate<T, T> same;
    private int slotsSeen;
    private boolean sawCursor;
    private boolean rejected;
    private boolean stopAfterConfirmation;

    ClickConfirmation(int slot, int sentState, T expectedSlotValue, T expectedCursorValue, BiPredicate<T, T> same) {
        this(sentState, Map.of(slot, expectedSlotValue), expectedCursorValue, true, same);
    }

    /** QUICK_MOVE leaves the cursor unchanged; vanilla does not send a redundant cursor delta. */
    static <T> ClickConfirmation<T> slotsOnly(int sentState, Map<Integer, T> changes, T cursor, BiPredicate<T, T> same) {
        if (changes.size() < 2) throw new IllegalArgumentException("expected source and destination changes");
        return new ClickConfirmation<>(sentState, changes, cursor, false, same);
    }

    private ClickConfirmation(int sentState, Map<Integer, T> changes, T cursor, boolean cursorChanges, BiPredicate<T, T> same) {
        if (!validState(sentState) || changes.keySet().stream().anyMatch(i -> i < 0)) {
            throw new IllegalArgumentException("invalid menu slot or state");
        }
        this.sentState = sentState;
        this.changes = Map.copyOf(changes);
        this.slots = this.changes.keySet().stream().sorted().toList();
        this.cursorValue = Objects.requireNonNull(cursor);
        this.cursorChanges = cursorChanges;
        this.same = Objects.requireNonNull(same);
    }

    static boolean validState(int state) {
        return state >= 0 && state <= STATE_MASK;
    }

    boolean changesSlot(int slot) { return changes.containsKey(slot); }

    Outcome slot(int state, int slot, T rawValue) {
        // Vanilla broadcasts changed slots in ascending menu order, advancing the state per slot.
        if (rejected || slotsSeen == slots.size() || state != nextState() || slot != slots.get(slotsSeen)
                || !same.test(changes.get(slot), rawValue)) return reject();
        slotsSeen++;
        return outcome();
    }

    Outcome cursor(T rawValue) {
        // A stateless cursor must follow its stateful slot(s). An unexpected cursor is interference.
        if (rejected || !cursorChanges || slotsSeen != slots.size() || sawCursor || !same.test(cursorValue, rawValue)) {
            return reject();
        }
        sawCursor = true;
        return outcome();
    }

    Outcome content(int state, T rawSlotValue, T rawCursorValue) {
        return slots.size() == 1 ? full(state, ignored -> rawSlotValue, rawCursorValue) : reject();
    }

    Outcome contents(int state, List<T> raw, T rawCursorValue) {
        return slots.getLast() < raw.size() ? full(state, raw::get, rawCursorValue) : reject();
    }

    private Outcome full(int state, IntFunction<T> rawSlot, T rawCursorValue) {
        // A complete snapshot advances the state once and cannot be mixed with incremental evidence.
        if (rejected || slotsSeen != 0 || sawCursor || state != nextState() || !same.test(cursorValue, rawCursorValue)) return reject();
        for (int slot : slots) {
            if (!same.test(changes.get(slot), rawSlot.apply(slot))) return reject();
        }
        slotsSeen = slots.size();
        sawCursor = cursorChanges;
        return outcome();
    }

    /** A stop cannot create evidence; it only prevents continuation after an already-sent click. */
    void stop() { stopAfterConfirmation = true; }

    private int nextState() { return (sentState + slotsSeen + 1) & STATE_MASK; }

    private Outcome reject() {
        rejected = true;
        return Outcome.REJECTED;
    }

    private Outcome outcome() {
        if (slotsSeen != slots.size() || cursorChanges && !sawCursor) return Outcome.WAITING;
        return stopAfterConfirmation ? Outcome.CONFIRMED_AND_STOP : Outcome.CONFIRMED;
    }
}
