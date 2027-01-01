package dev.stashroute.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BatchCancelPressGateTest {
    @Test void longPressProducesOneActionAndReleaseArmsTheNextPress() {
        var gate = new BatchCancelPressGate();
        assertTrue(gate.accept(true, true, true));
        assertFalse(gate.accept(true, true, true));
        assertFalse(gate.accept(true, true, true));
        assertFalse(gate.accept(true, false, false));
        assertTrue(gate.accept(true, true, true));
    }

    @Test void quickTapIsNotLostAndDoesNotSwallowTheNextPress() {
        var gate = new BatchCancelPressGate();
        assertTrue(gate.accept(true, false, true));
        assertTrue(gate.accept(true, true, true));
        assertFalse(gate.accept(true, true, true));
    }

    @Test void clickOutsideFocusedWindowIsDiscardedAndDoesNotReplay() {
        var gate = new BatchCancelPressGate();
        assertFalse(gate.accept(false, true, true));
        assertFalse(gate.accept(true, true, true));
        assertFalse(gate.accept(true, false, false));
        assertTrue(gate.accept(true, true, true));
    }
}
