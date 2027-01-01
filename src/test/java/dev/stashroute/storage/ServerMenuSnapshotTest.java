package dev.stashroute.storage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ServerMenuSnapshotTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void requiresFullServerSnapshotAndExactMenuObject() {
        var firstMenu = new Object();
        var reusedId = new Object();
        var snapshot = new ServerMenuSnapshot(firstMenu, 4, 27);
        var full = packet(27);
        assertFalse(snapshot.applySlot(firstMenu, 4, 0, new ItemStack(Items.DIAMOND)));
        assertFalse(snapshot.install(reusedId, 4, full));
        assertFalse(snapshot.install(firstMenu, 5, full));
        assertFalse(snapshot.install(firstMenu, 4, full.subList(0, 27)));
        assertNull(snapshot.slots());
        assertTrue(snapshot.install(firstMenu, 4, full));
        assertEquals(27, snapshot.slots().size());
        assertTrue(snapshot.slots().stream().allMatch(ItemStack::isEmpty));
        assertFalse(snapshot.applySlot(reusedId, 4, 0, new ItemStack(Items.DIAMOND)));
        assertNull(new ServerMenuSnapshot(reusedId, 4, 27).slots());
    }

    @Test
    void copiesServerStacksAndNeverIncludesPlayerSlots() {
        var menu = new Object();
        var snapshot = new ServerMenuSnapshot(menu, 7, 54);
        var contents = packet(54);
        var diamonds = new ItemStack(Items.DIAMOND, 8);
        contents.set(53, diamonds);
        contents.set(54, new ItemStack(Items.EMERALD, 32));
        assertTrue(snapshot.install(menu, 7, contents));
        assertFalse(snapshot.applySlot(menu, 7, 54, new ItemStack(Items.EMERALD, 64)));
        assertFalse(snapshot.applySlot(menu, 7, -1, new ItemStack(Items.EMERALD, 64)));
        diamonds.setCount(1);
        assertEquals(54, snapshot.slots().size());
        assertEquals(8, snapshot.slots().get(53).getCount());
        snapshot.slots().get(53).setCount(4);
        assertEquals(8, snapshot.slots().get(53).getCount());
        assertTrue(snapshot.applySlot(menu, 7, 53, ItemStack.EMPTY));
        assertTrue(snapshot.slots().get(53).isEmpty());
    }

    @Test
    void predictedClickDiscardsOpeningStockUntilAFullReplyEvenIfEveryStorageSlotIsEchoed() {
        for (int storageSlots : new int[] {27, 54}) {
            var menu = new Object();
            var snapshot = new ServerMenuSnapshot(menu, 7, storageSlots);
            var opening = packet(storageSlots);
            opening.set(0, new ItemStack(Items.DIAMOND, 64));
            assertTrue(snapshot.install(menu, 7, opening));
            assertTrue(snapshot.observedAtMillis() > 0);

            // Shift-click can be accepted silently because vanilla sent the predicted slot hashes.
            snapshot.invalidatePrediction(menu, 7);
            assertNull(snapshot.slots(), "classification must not save the opening stock");
            assertEquals(0, snapshot.observedAtMillis());
            for (int slot = 0; slot < storageSlots; slot++) {
                assertFalse(snapshot.applySlot(menu, 7, slot, ItemStack.EMPTY));
            }
            assertFalse(snapshot.applySlot(menu, 7, storageSlots, new ItemStack(Items.DIAMOND, 64)));
            assertFalse(snapshot.applySlot(menu, -1, -1, ItemStack.EMPTY));
            assertNull(snapshot.slots(), "partial replies cannot confirm the other predicted changes");
            assertEquals(0, snapshot.observedAtMillis());

            var refreshed = packet(storageSlots);
            refreshed.set(storageSlots, new ItemStack(Items.DIAMOND, 64));
            assertTrue(snapshot.install(menu, 7, refreshed));
            assertTrue(snapshot.slots().stream().allMatch(ItemStack::isEmpty));
            assertEquals(storageSlots, snapshot.slots().size());
            assertTrue(snapshot.observedAtMillis() > 0);
            // Unpredicted manual and automatic clicks still use ordinary server slot replies.
            assertTrue(snapshot.applySlot(menu, 7, 0, new ItemStack(Items.DIAMOND, 3)));
            assertEquals(3, snapshot.slots().getFirst().getCount());
        }
    }

    @Test
    void wrongMenuOrIncompleteFullReplyCannotRepairAnInvalidatedSnapshot() {
        var menu = new Object();
        var replacement = new Object();
        var snapshot = new ServerMenuSnapshot(menu, 7, 27);
        assertTrue(snapshot.install(menu, 7, packet(27)));
        snapshot.invalidatePrediction(menu, 7);

        assertFalse(snapshot.install(replacement, 7, packet(27)));
        assertFalse(snapshot.install(menu, 8, packet(27)));
        assertFalse(snapshot.install(menu, 7, packet(54)));
        assertFalse(snapshot.install(menu, 7, packet(27).subList(0, 27)));
        assertNull(snapshot.slots());
        assertEquals(0, snapshot.observedAtMillis());

        var full = packet(27);
        full.set(0, new ItemStack(Items.DIAMOND, 5));
        assertTrue(snapshot.install(menu, 7, full));
        full.getFirst().setCount(1);
        assertEquals(5, snapshot.slots().getFirst().getCount());
        snapshot.invalidatePrediction(menu, 7);
        assertNull(snapshot.slots(), "a later prediction must invalidate a repaired snapshot again");
    }

    @Test
    void predictionIsScopedToTheExactMenuAndDoesNotPoisonTheNextOpen() {
        var menu = new Object();
        var nextMenu = new Object();
        var snapshot = new ServerMenuSnapshot(menu, 7, 27);
        assertTrue(snapshot.install(menu, 7, packet(27)));
        long observed = snapshot.observedAtMillis();
        snapshot.invalidatePrediction(nextMenu, 7);
        snapshot.invalidatePrediction(menu, 8);
        assertNotNull(snapshot.slots());
        assertEquals(observed, snapshot.observedAtMillis());

        snapshot.invalidatePrediction(menu, 7);
        snapshot.invalidatePrediction(menu, 7);
        var next = new ServerMenuSnapshot(nextMenu, 7, 27);
        // A click before the initial full sync must not permit partial replies to build a scan.
        next.invalidatePrediction(nextMenu, 7);
        assertFalse(next.applySlot(nextMenu, 7, 0, ItemStack.EMPTY));
        assertTrue(next.install(nextMenu, 7, packet(27)));
        assertNotNull(next.slots());
        assertNull(snapshot.slots());
    }

    @Test
    void expiresTheAttemptWithoutAllowingAClockReset() {
        assertTrue(PendingMenuOpen.fresh(42, 42, 0));
        assertTrue(PendingMenuOpen.fresh(42, 49, 200_000_000L));
        assertFalse(PendingMenuOpen.fresh(42, 80, 200_000_000L));
        assertFalse(PendingMenuOpen.fresh(42, 43, 2_000_000_000L));
        assertFalse(PendingMenuOpen.fresh(42, 41, 0));
    }

    private static List<ItemStack> packet(int storageSlots) {
        return new ArrayList<>(Collections.nCopies(storageSlots + 36, ItemStack.EMPTY));
    }
}
