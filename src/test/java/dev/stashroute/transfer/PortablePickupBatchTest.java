package dev.stashroute.transfer;

import static dev.stashroute.transfer.ClickConfirmation.Outcome.CONFIRMED;
import static dev.stashroute.transfer.ClickConfirmation.Outcome.REJECTED;
import static dev.stashroute.transfer.ClickConfirmation.Outcome.WAITING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PortablePickupBatchTest {
    private static final int STORAGE = 27, STAGING = 28;

    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @Test void packingCountsPlayerAndStorageRevisionsAcrossTheWrap() {
        var slots = inventory();
        slots[STAGING] = stack(18);
        var before = slots.clone();
        var clicks = PortablePickupBatch.append(0, 32766, STORAGE, 2, stack(1), move(STAGING, 0, 18, 0, 18), slots);
        assertEquals(List.of(32766, 32767), clicks.stream().map(PortablePickupBatch.Click::sentState).toList());
        assertEquals(List.of(32767, 0), clicks.stream().map(PortablePickupBatch.Click::slotState).toList());
        assertEquals(List.of(32767, 1), clicks.stream().map(PortablePickupBatch.Click::lastState).toList());
        assertEquals(List.of(0, 18), clicks.stream().map(click -> click.beforeCursor().getCount()).toList());
        assertTrue(slots[STAGING].isEmpty());
        assertEquals(18, slots[0].getCount());
        assertEquals(18, before[STAGING].getCount());
        assertTrue(before[0].isEmpty());
    }

    @Test void unpackingRequiresTheBoundOuterBeforeAcceptingTheCursor() {
        var slots = inventory();
        slots[2] = stack(12);
        var clicks = PortablePickupBatch.append(2, 4, STORAGE, 2, stack(1), move(2, STAGING, 12, 0, 12), slots);
        var storage = clicks.getFirst();
        var evidence = storage.evidence();
        assertFalse(storage.expectsOuter(4, 5), "outer delta cannot precede primary storage delta");
        assertEquals(WAITING, evidence.slot(5, 2, ItemStack.EMPTY));
        assertEquals(REJECTED, storage.confirmCursor(5, evidence, stack(12)),
                "out-of-band outer observations do not advance the bound state");
        assertTrue(storage.expectsOuter(5, 6));
        assertFalse(storage.expectsOuter(6, 7), "a second outer delta is unexpected");
        assertEquals(CONFIRMED, storage.confirmCursor(6, evidence, stack(12)));
        var stage = clicks.getLast();
        assertFalse(stage.expectsOuter(7, 8));
        var stageEvidence = stage.evidence();
        assertEquals(WAITING, stageEvidence.slot(7, STAGING, stack(12)));
        assertEquals(CONFIRMED, stage.confirmCursor(7, stageEvidence, ItemStack.EMPTY));
    }

    @Test void budgetStopsAtWholeMoveEvenForAnExactPartialStack() {
        var slots = inventory();
        var original = stack(64);
        slots[STAGING] = original;
        var move = move(STAGING, 0, 64, 0, 30);
        int needed = move.plan().steps().size();
        assertTrue(PortablePickupBatch.append(0, 0, STORAGE, needed - 1, stack(1), move, slots).isEmpty());
        assertSame(original, slots[STAGING]);
        assertTrue(slots[0].isEmpty());
        var clicks = PortablePickupBatch.append(0, 0, STORAGE, needed, stack(1), move, slots);
        assertEquals(needed, clicks.size());
        assertTrue(clicks.getLast().afterCursor().isEmpty());
        assertEquals(30, clicks.stream().mapToInt(click -> click.step().credit()).sum());
        assertEquals(30, slots[0].getCount());
        assertEquals(34, slots[STAGING].getCount());
        assertEquals(64, original.getCount());
    }

    @Test void anOversizedExactMoveSplitsOnlyAtACursorEmptyBoundary() {
        var ordinary = PickupPlanner.plan(64, 64, 0, 64, 45).orElseThrow();
        var prefix = PortablePickupBatch.fit(ordinary, 64, 64, 2);
        assertEquals(32, prefix.amount());
        assertEquals(2, prefix.steps().size());
        assertEquals(new PickupPlanner.Counts(32, 32, 0), prefix.steps().getLast().after());
        assertTrue(PortablePickupBatch.fit(ordinary, 64, 64, 1) == null);
        assertEquals(45, ordinary.amount(), "fallback retains the original full exact move");
    }

    private static ItemStack[] inventory() {
        var items = new ItemStack[63];
        Arrays.fill(items, ItemStack.EMPTY);
        return items;
    }

    private static TransferInventory.Move move(int source, int target, int size, int occupied, int requested) {
        return new TransferInventory.Move(source, target, PickupPlanner.plan(size, 64, occupied, 64, requested).orElseThrow());
    }

    private static ItemStack stack(int count) { return new ItemStack(Items.STONE, count); }
}
