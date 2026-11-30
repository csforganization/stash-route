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
}
