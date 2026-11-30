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
