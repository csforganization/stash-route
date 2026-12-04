package dev.stashroute.panel;

import dev.stashroute.panel.SelectionQueue.Gesture;
import dev.stashroute.panel.SelectionQueue.Target;
import dev.stashroute.panel.TransferOrder.Direction;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.List;
import java.util.function.ToLongBiFunction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SelectionQueueTest {
    @BeforeAll
    static void bootstrap() {
        VanillaTestBootstrap.initialize();
    }

    @Test
    void sourceSlotsAreIndependentAndRepeatSelectionCancelsOnlyThatEntry() {
        ItemIdentity diamonds = ItemIdentity.of(new ItemStack(Items.DIAMOND));
        Target hotbar = Target.deposit(3);
        Target backpack = Target.deposit(30);
        SelectionQueue queue = new SelectionQueue();
        queue.put(hotbar, diamonds, 16L);
        queue.put(backpack, diamonds, 20L);
        queue.put(Target.withdraw(diamonds), diamonds, 4_000_000_000L);

        assertTrue(queue.remove(hotbar));
        assertFalse(queue.remove(hotbar));
        List<TransferOrder> orders = queue.orders();
        assertEquals(2, orders.size());
        assertEquals(Direction.DEPOSIT, orders.get(0).direction());
        assertEquals(30, orders.get(0).inventorySlot());
        assertEquals(Direction.WITHDRAW, orders.get(1).direction());
        assertEquals(-1, orders.get(1).inventorySlot());
        assertEquals(4_000_000_000L, orders.get(1).amount());
    }

    @Test
    void revalidationRemovesChangedOrShrunkenSourcesWithoutClamping() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 50);
        ItemIdentity exact = ItemIdentity.of(diamonds);
        Target changed = Target.deposit(1);
        Target shrunk = Target.deposit(2);
        Target intact = Target.deposit(3);
        SelectionQueue queue = new SelectionQueue();
        queue.put(changed, exact, 10);
        queue.put(shrunk, exact, 10);
        queue.put(intact, exact, 10);
        queue.put(Target.withdraw(exact), exact, 80);
        ItemStack renamed = diamonds.copy();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Unexpected"));
        ItemStack[] live = {ItemStack.EMPTY, renamed, diamonds.copyWithCount(9), diamonds};
        ToLongBiFunction<Target, ItemIdentity> maxima = (target, item) -> {
            if (target.direction() == Direction.WITHDRAW) return 50;
            return item.availableIn(live[target.inventorySlot()]);
        };

        assertEquals(3, queue.revalidate(maxima));
        assertEquals(List.of(intact), queue.entries().stream().map(SelectionQueue.Entry::target).toList());
        assertEquals(10, queue.orders().getFirst().amount());
    }

    @Test
    void shiftDragOnlyVisitsEachPhysicalSlotOnceEvenIfItWasEmpty() {
        Gesture drag = new Gesture();
        assertTrue(drag.visitSlot(30)); // No item to select on the first pass.
        assertFalse(drag.visitSlot(30)); // An item appearing here must not change the same gesture.
        assertTrue(drag.visitSlot(31));
        assertTrue(new Gesture().visitSlot(30));
    }

    @Test
    void shiftDragOnlyTogglesEachExactTargetOncePerGesture() {
        ItemStack diamond = new ItemStack(Items.DIAMOND);
        Target plain = Target.withdraw(ItemIdentity.of(diamond));
        Gesture drag = new Gesture();
        assertTrue(drag.visitTarget(Target.deposit(3)));
        assertFalse(drag.visitTarget(Target.deposit(3)));
        assertTrue(drag.visitTarget(Target.deposit(4)));
        assertTrue(drag.visitTarget(plain));
        assertFalse(drag.visitTarget(Target.withdraw(ItemIdentity.of(diamond.copy()))));
        diamond.set(DataComponents.CUSTOM_NAME, Component.literal("Other"));
        Target named = Target.withdraw(ItemIdentity.of(diamond));
        assertTrue(drag.visitTarget(named));
        assertTrue(new Gesture().visitTarget(plain));
    }

    @Test
    void parsesWholeLongAmountsButRejectsOverflowAndOutOfRange() {
        assertEquals(4_000_000_000L, SelectionQueue.parseAmount("4000000000", Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, SelectionQueue.parseAmount(Long.toString(Long.MAX_VALUE), Long.MAX_VALUE));
        assertEquals(0, SelectionQueue.parseAmount("9223372036854775808", Long.MAX_VALUE));
        assertEquals(0, SelectionQueue.parseAmount("10000000000000000000", Long.MAX_VALUE));
        assertEquals(Long.MAX_VALUE, AmountScreen.parseAmountInput(Long.toString(Long.MAX_VALUE), Long.MAX_VALUE));
        assertEquals(0, AmountScreen.parseAmountInput("00000000000000000001", Long.MAX_VALUE));
        assertEquals(0, AmountScreen.parseAmountInput("00000000000000000001" + "0".repeat(45), Long.MAX_VALUE));
        assertEquals(0, SelectionQueue.parseAmount("4.0", 99));
        assertEquals(0, SelectionQueue.parseAmount("0", 99));
        assertEquals(0, SelectionQueue.parseAmount("100", 99));
    }

    @Test
    void amountEditPreservesOrderingAndExportedStacksDoNotAliasQueue() {
        ItemIdentity diamonds = ItemIdentity.of(new ItemStack(Items.DIAMOND));
        SelectionQueue queue = new SelectionQueue();
        Target first = Target.deposit(0);
        queue.put(first, diamonds, 1);
        queue.put(Target.deposit(35), diamonds, 2);
        queue.put(first, diamonds, 18);
        TransferOrder order = queue.orders().getFirst();
        order.item().set(DataComponents.CUSTOM_NAME, Component.literal("Caller modification"));
        assertEquals(18, order.amount());
        assertEquals(0, order.inventorySlot());
        assertTrue(diamonds.matches(order.item()));
        assertTrue(diamonds.matches(queue.orders().getFirst().item()));
    }
}
