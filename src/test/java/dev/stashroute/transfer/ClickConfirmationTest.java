package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClickConfirmationTest {
    @Test
    void statelessCursorMustFollowAStatefulSlot() {
        var outOfOrder = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, outOfOrder.cursor("12 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, outOfOrder.slot(8, 4, "50 stones"));

        var ordered = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.WAITING, ordered.slot(8, 4, "50 stones"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED, ordered.cursor("12 stones"));
    }

    @Test
    void aMatchingSlotWithTheWrongCursorDoesNotConfirm() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(8, 4, "50 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("11 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("12 stones"));
    }

    @Test
    void aMatchingCursorWithTheWrongSlotValueDoesNotConfirm() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.slot(8, 4, "50 moss"));
    }

    @Test
    void theSameStateAndSkippedStatesAreNeverAcknowledgements() {
        var stale = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        var skipped = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, stale.slot(7, 4, "50 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, skipped.slot(9, 4, "50 stones"));
    }

    @Test
    void stateWrapAndAtomicFullSnapshotsAreSupported() {
        var click = new ClickConfirmation<>(4, 32767, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.CONFIRMED, click.content(0, "50 stones", "12 stones"));
        assertTrue(ClickConfirmation.validState(32767));
        assertFalse(ClickConfirmation.validState(32768));
    }

    @Test
    void unrelatedSlotChangesAreInterferenceNotEvidence() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.slot(8, 5, "50 stones"));
    }

    @Test
    void aStopRequestBeforeEvidenceCanDrainOnlyTheAlreadySentStep() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        click.stop();
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(8, 4, "50 stones"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED_AND_STOP, click.cursor("12 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("12 stones"));
    }

    @Test
    void focusLossBetweenSlotAndCursorStillReturnsConfirmedAndStop() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(8, 4, "50 stones"));
        click.stop();
        assertEquals(ClickConfirmation.Outcome.CONFIRMED_AND_STOP, click.cursor("12 stones"));
    }

    @Test
    void aStopRequestNeverMakesIncompleteOrIncorrectEvidenceCreditworthy() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(8, 4, "50 stones"));
        click.stop();
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("11 stones"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("12 stones"));
    }

    @Test
    void exactAtomicSnapshotCanSettleAnAlreadySentClickAfterAStop() {
        var click = new ClickConfirmation<>(4, 32767, "50 stones", "12 stones", String::equals);
        click.stop();
        assertEquals(ClickConfirmation.Outcome.CONFIRMED_AND_STOP, click.content(0, "50 stones", "12 stones"));
    }

    @Test
    void aMatchingComponentStackWithAWrongCountOrAnEmptyCursorIsNotAccepted() {
        var click = new ClickConfirmation<>(4, 7, "50 stones", "12 stones", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.content(8, "49 stones", "empty"));
    }

    @Test
    void quickMoveCreditsOnlyAfterEveryExpectedSlotAndNoCursorDelta() {
        var click = whole(32766);
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(32767, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(0, 29, "64 bricks"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED, click.slot(1, 35, "50 bricks"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, click.cursor("empty"));
    }

    @Test
    void quickMoveRejectsWrongValueOrderOrExtraSlotBeforeItCanCredit() {
        assertEquals(ClickConfirmation.Outcome.REJECTED, whole(7).slot(8, 29, "64 bricks"));
        var skipped = whole(7);
        assertEquals(ClickConfirmation.Outcome.WAITING, skipped.slot(8, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, skipped.slot(10, 29, "64 bricks"));
        var wrong = whole(7);
        assertEquals(ClickConfirmation.Outcome.WAITING, wrong.slot(8, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, wrong.slot(9, 29, "63 bricks"));
        var duplicate = whole(7);
        assertEquals(ClickConfirmation.Outcome.WAITING, duplicate.slot(8, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, duplicate.slot(9, 0, "empty"));
    }

    @Test
    void cancelledQuickMoveStillNeedsEveryExpectedChange() {
        var click = whole(12);
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(13, 0, "empty"));
        click.stop();
        assertEquals(ClickConfirmation.Outcome.WAITING, click.slot(14, 29, "64 bricks"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED_AND_STOP, click.slot(15, 35, "50 bricks"));
        var unexpectedCursor = whole(12);
        assertEquals(ClickConfirmation.Outcome.REJECTED, unexpectedCursor.cursor("empty"));
    }

    @Test
    void quickMoveAcceptsExactFullSnapshotButDoesNotMixEvidence() {
        var raw = new java.util.ArrayList<>(java.util.Collections.nCopies(36, "empty"));
        raw.set(29, "64 bricks");
        raw.set(35, "50 bricks");
        var afterStop = whole(32767);
        afterStop.stop();
        assertEquals(ClickConfirmation.Outcome.CONFIRMED_AND_STOP, afterStop.contents(0, raw, "empty"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, whole(7).contents(8, raw, "not empty"));
        var mixed = whole(7);
        assertEquals(ClickConfirmation.Outcome.WAITING, mixed.slot(8, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.REJECTED, mixed.contents(9, raw, "empty"));
        raw.set(35, "49 bricks");
        assertEquals(ClickConfirmation.Outcome.REJECTED, whole(7).contents(8, raw, "empty"));
    }

    @Test
    void successiveWholeMovesCanConfirmWithoutATickBetweenTheirRawPackets() {
        var first = whole(32766);
        assertEquals(ClickConfirmation.Outcome.WAITING, first.slot(32767, 0, "empty"));
        assertEquals(ClickConfirmation.Outcome.WAITING, first.slot(0, 29, "64 bricks"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED, first.slot(1, 35, "50 bricks"));

        var changes = java.util.Map.of(2, "empty", 34, "64 bricks");
        var second = ClickConfirmation.slotsOnly(1, changes, "empty", String::equals);
        assertEquals(ClickConfirmation.Outcome.WAITING, second.slot(2, 2, "empty"));
        assertEquals(ClickConfirmation.Outcome.CONFIRMED, second.slot(3, 34, "64 bricks"));
        var stale = ClickConfirmation.slotsOnly(0, changes, "empty", String::equals);
        assertEquals(ClickConfirmation.Outcome.REJECTED, stale.slot(2, 2, "empty"));
    }

    private static ClickConfirmation<String> whole(int state) {
        return ClickConfirmation.slotsOnly(state, java.util.Map.of(35, "50 bricks", 0, "empty", 29, "64 bricks"),
                "empty", String::equals);
    }
}
