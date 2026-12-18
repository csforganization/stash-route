package dev.stashroute.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.stashroute.panel.TransferOrder;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

final class WholeStackMoveTest {
    private static final InventoryProfilesSlots.Policy IPN = new InventoryProfilesSlots.Policy(true, Set.of());

    @BeforeAll static void bootstrap() { VanillaTestBootstrap.initialize(); }

    @Test void doubleChestWithdrawalMergesInReverseOrderThenUsesFirstEmptyInReverse() throws Exception {
        var fixture = Fixture.chest(54);
        fixture.storage().setItem(2, stone(20));
        fixture.inventory().setItem(7, stone(62));
        fixture.inventory().setItem(5, stone(61));
        var binding = fixture.snapshot();

        var plan = assertPlan(fixture, binding, withdraw(stone(1), 20), 20, IPN,
                2, Map.of(2, ItemStack.EMPTY, binding.playerSlots[8], stone(15),
                        binding.playerSlots[7], stone(64), binding.playerSlots[5], stone(64)));
        assertEquals(List.of(2, binding.playerSlots[5], binding.playerSlots[7], binding.playerSlots[8]),
                new ArrayList<>(plan.changes().keySet()));
    }

    @Test void depositUsesOnlyExplicitPlayerSlotAndMergesForwardBeforeAnyEmptySlot() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.inventory().setItem(9, stone(20));
        fixture.inventory().setItem(10, stone(20));
        fixture.storage().setItem(1, stone(50));
        fixture.storage().setItem(5, stone(60));
        var differentlyNamed = stone(1);
        differentlyNamed.set(DataComponents.CUSTOM_NAME, Component.literal("Different components"));
        fixture.storage().setItem(8, differentlyNamed);
        var binding = fixture.snapshot();
        int source = binding.playerSlots[9];

        assertPlan(fixture, binding, deposit(9, stone(1), 20), 20, locked(10), source,
                Map.of(source, ItemStack.EMPTY, 0, stone(2), 1, stone(64), 5, stone(64)));
        assertEquals(20, fixture.inventory().getItem(10).getCount());
        assertTrue(ItemStack.matches(differentlyNamed, fixture.storage().getItem(8)));
    }

    @Test void approvedQuantityContainsWholeSourceButDoesNotExceedOrderRemainder() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(36));
        fixture.storage().setItem(2, stone(17));
        fixture.storage().setItem(3, stone(30));
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 64);

        assertNull(predict(fixture, binding, order, 16, IPN));
        assertNull(predict(fixture, binding, order, 65, IPN));
        assertPlan(fixture, binding, order, 31, IPN, 3,
                Map.of(3, ItemStack.EMPTY, binding.playerSlots[8], stone(30)));
    }

    @Test void insufficientRoomDeclinesEvenThoughVanillaWouldMoveAPartialStack() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(12));
        for (int i = 0; i < TransferMenu.PLAYER_SLOTS; i++) fixture.inventory().setItem(i, stone(64));
        fixture.inventory().setItem(8, stone(60));
        var binding = fixture.snapshot();

        assertNull(predict(fixture, binding, withdraw(stone(1), 12), 12, IPN));
        assertTrue(binding.matchesLive());
        fixture.menu().quickMoveStack(null, 0); // Oracle on the detached unit-test fixture only.
        assertEquals(8, fixture.storage().getItem(0).getCount(), "Vanilla would make an unsafe partial move here");
    }

    @Test void selectedOrLockedMergeIsNotSkippedForAnUnlockedEmptySlot() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(8));
        fixture.inventory().setItem(7, stone(60));
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 8);

        assertNull(predict(fixture, binding, order, 8, locked(7)));
        fixture.inventory().setSelectedSlot(7);
        assertNull(predict(fixture, binding, order, 8, IPN));
        assertTrue(binding.matchesLive());
    }

    @Test void firstEmptyLockedOrSelectedIsNotSkippedForLaterEmptySlots() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(8));
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 8);

        assertNull(predict(fixture, binding, order, 8, locked(8)));
        fixture.inventory().setSelectedSlot(8);
        assertNull(predict(fixture, binding, order, 8, IPN));
        assertTrue(binding.matchesLive());
    }

    @Test void optionalLockPolicyOnlyBlocksSlotsTheMoveWouldChange() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(1, stone(8));
        fixture.inventory().setItem(7, stone(56));
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 8);

        assertPlan(fixture, binding, order, 8, locked(8), 1,
                Map.of(1, ItemStack.EMPTY, binding.playerSlots[7], stone(64)));
    }

    @Test void vanillaNativePlanUsesFreshAcknowledgedSlotsForEachStackAndEachOrder() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(64));
        fixture.storage().setItem(1, stone(64));
        var withdrawal = withdraw(stone(1), 128);
        var vanilla = InventoryProfilesSlots.Policy.VANILLA;
        var first = fixture.snapshot();
        assertPlan(fixture, first, withdrawal, 128, vanilla, 0,
                Map.of(0, ItemStack.EMPTY, first.playerSlots[8], stone(64)));
        assertNull(predict(fixture, first, withdrawal, 64, vanilla), "the pre-click snapshot is no longer exact");

        var second = fixture.snapshot();
        assertPlan(fixture, second, withdrawal, 64, vanilla, 1,
                Map.of(1, ItemStack.EMPTY, second.playerSlots[7], stone(64)));
        var third = fixture.snapshot();
        assertPlan(fixture, third, deposit(7, stone(1), 64), 64, vanilla, third.playerSlots[7],
                Map.of(third.playerSlots[7], ItemStack.EMPTY, 0, stone(64)));
        var fourth = fixture.snapshot();
        assertPlan(fixture, fourth, deposit(8, stone(1), 64), 64, vanilla, fourth.playerSlots[8],
                Map.of(fourth.playerSlots[8], ItemStack.EMPTY, 1, stone(64)));
    }

    @Test void fullInventoryBatchUsesOneDistinctSourcePerActionWithoutMutatingTheSnapshot() throws Exception {
        var fixture = Fixture.chest(54);
        for (int i = 0; i < 35; i++) fixture.storage().setItem(i, stone(64));
        fixture.inventory().setItem(0, new ItemStack(Items.DIAMOND)); // Existing selected hand is protected.
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 35 * 64L);
        var first = predict(fixture, binding, order, order.amount(), InventoryProfilesSlots.Policy.VANILLA);
        var steps = WholeStackMove.batch(binding, fixture.inventory(), List.of(order), 0, order.amount(),
                InventoryProfilesSlots.Policy.VANILLA, 36, index -> true, first);
        assertEquals(35, steps.size());
        assertEquals(35, steps.stream().map(step -> step.plan().source()).distinct().count());
        assertTrue(binding.matchesLive(), "Planning must not write any predicted changes into the real menu");
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            assertEquals(binding.state + i * 2, step.state());
            assertFalse(step.plan().changes().containsKey(binding.playerSlots[0]));
            assertFalse(fixture.menu().quickMoveStack(null, step.plan().source()).isEmpty());
            step.plan().changes().forEach((slot, stack) ->
                    assertTrue(ItemStack.matches(stack, fixture.menu().getSlot(slot).getItem())));
        }
        assertEquals(1, fixture.inventory().getItem(0).getCount());
    }

    @Test void batchStopsBeforeLockedSlotOrUnselectedDirectionAndRespectsLimit() throws Exception {
        var fixture = Fixture.chest(27);
        for (int i = 8; i < 16; i++) fixture.inventory().setItem(i, stone(64));
        var binding = fixture.snapshot();
        var orders = List.of(deposit(8, stone(1), 64), deposit(9, stone(1), 64), deposit(10, stone(1), 64),
                withdraw(stone(1), 64), deposit(12, stone(1), 64));
        var first = predict(fixture, binding, orders.getFirst(), 64, IPN);
        assertEquals(List.of(0, 1, 2), WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, IPN,
                36, i -> true, first).stream().map(WholeStackMove.BatchStep::orderIndex).toList());
        assertEquals(2, WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, IPN,
                2, i -> true, first).size());
        assertEquals(1, WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, locked(9),
                36, i -> true, first).size());
        assertEquals(1, WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, IPN,
                36, i -> i == 0, first).size());
        fixture.inventory().setSelectedSlot(8);
        assertTrue(WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, IPN, 36, i -> true, first).isEmpty());
    }

    @Test void batchUsesVariableSlotCountAndWrapsStateBeforeSendingNextAction() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(32));
        fixture.storage().setItem(1, stone(16));
        fixture.inventory().setItem(8, stone(60));
        fixture.inventory().setItem(6, stone(60));
        for (int i = 0; i < ClickConfirmation.STATE_MASK; i++) fixture.menu().incrementStateId();
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 48);
        var first = predict(fixture, binding, order, 48, IPN);
        assertNotNull(first);
        assertEquals(4, first.changes().size());
        var steps = WholeStackMove.batch(binding, fixture.inventory(), List.of(order), 0, 48, IPN, 36, i -> true, first);
        assertEquals(List.of(ClickConfirmation.STATE_MASK, 3), steps.stream().map(WholeStackMove.BatchStep::state).toList());
        assertEquals(48, steps.stream().mapToInt(step -> step.plan().amount()).sum());
    }

    @Test void batchDoesNotBreakExactSmallSplitPlanningAfterAWholeAction() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(64));
        fixture.storage().setItem(1, new ItemStack(Items.DIAMOND, 64));
        fixture.storage().setItem(2, new ItemStack(Items.DIAMOND, 10));
        var binding = fixture.snapshot();
        var orders = List.of(withdraw(stone(1), 64), withdraw(new ItemStack(Items.DIAMOND, 1), 32));
        var first = predict(fixture, binding, orders.getFirst(), 64, IPN);
        assertEquals(1, WholeStackMove.batch(binding, fixture.inventory(), orders, 0, 64, IPN, 36, i -> true, first).size());
    }

    @Test void depositDeclinesPartialLockedOrComponentMismatchedSource() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.inventory().setItem(0, stone(64));
        fixture.inventory().setItem(1, stone(30));
        var binding = fixture.snapshot();
        var named = stone(1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Different components"));

        assertNull(predict(fixture, binding, deposit(0, stone(1), 64), 30, IPN));
        assertNull(predict(fixture, binding, deposit(0, stone(1), 64), 64, locked(0)));
        assertNull(predict(fixture, binding, deposit(0, named, 64), 64, IPN));
        assertTrue(binding.matchesLive());
    }

    @Test void exactShulkerMenuSupportsItsRealSlotRuleAndRejectsNestedShulkers() throws Exception {
        var fixture = Fixture.shulker();
        var shulker = new ItemStack(Items.SHULKER_BOX);
        fixture.inventory().setItem(0, shulker);
        fixture.inventory().setItem(1, stone(10));
        var binding = fixture.snapshot();

        assertNull(predict(fixture, binding, deposit(0, shulker, 1), 1, IPN));
        int source = binding.playerSlots[1];
        assertPlan(fixture, binding, deposit(1, stone(1), 10), 10, IPN, source,
                Map.of(source, ItemStack.EMPTY, 0, stone(10)));
        assertPlan(fixture, fixture.snapshot(), withdraw(stone(1), 10), 10, IPN, 0,
                Map.of(0, ItemStack.EMPTY, binding.playerSlots[8], stone(10)));
    }

    @Test void shiftMovesBundleStacksWithoutInvokingPickupOverrides() throws Exception {
        var fixture = Fixture.chest(27);
        var bundle = new ItemStack(Items.BUNDLE);
        fixture.storage().setItem(0, bundle);
        var componentBundle = stone(1);
        componentBundle.set(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY);
        fixture.storage().setItem(1, componentBundle);
        var binding = fixture.snapshot();

        assertFalse(VanillaItemClicks.pickup(bundle));
        assertFalse(VanillaItemClicks.pickup(componentBundle));
        assertPlan(fixture, binding, withdraw(bundle, 1), 1, IPN, 0,
                Map.of(0, ItemStack.EMPTY, binding.playerSlots[8], bundle));
        var next = fixture.snapshot();
        assertPlan(fixture, next, withdraw(componentBundle, 1), 1, IPN, 1,
                Map.of(1, ItemStack.EMPTY, next.playerSlots[7], componentBundle));
    }

    @Test void rejectsUnprovenMenuTypesSlotOrderAndModifiedSlots() throws Exception {
        var inventory = inventory();
        var storage = new SimpleContainer(27);
        storage.setItem(0, stone(8));
        var order = withdraw(stone(1), 8);
        var subclass = new ChestMenu(MenuType.GENERIC_9x3, 1, inventory, storage, 3) {};
        assertNull(predict(new Fixture(inventory, storage, subclass), snapshot(subclass, storage), order, 8, IPN));

        var wrongType = new ChestMenu(MenuType.GENERIC_9x6, 1, inventory, storage, 3);
        assertNull(predict(new Fixture(inventory, storage, wrongType), snapshot(wrongType, storage), order, 8, IPN));

        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(8));
        var binding = fixture.snapshot();
        binding.playerSlots[8] = binding.playerSlots[7];
        assertNull(predict(fixture, binding, order, 8, IPN));

        // Even a slot vanilla would not touch can change the ordering contract if a mod replaces it.
        var custom = new TestContainerSlot(fixture.storage(), 12);
        custom.index = 12;
        fixture.menu().slots.set(12, custom);
        assertNull(predict(fixture, fixture.snapshot(), order, 8, IPN));
    }

    @Test void refusesChangedLiveSnapshotOrNonEmptyCursor() throws Exception {
        var fixture = Fixture.chest(27);
        fixture.storage().setItem(0, stone(10));
        var binding = fixture.snapshot();
        var order = withdraw(stone(1), 10);
        fixture.inventory().setItem(8, stone(63));
        assertNull(predict(fixture, binding, order, 10, IPN));

        binding = fixture.snapshot();
        fixture.menu().setCarried(stone(1));
        assertNull(predict(fixture, binding, order, 10, IPN));
        fixture.menu().setCarried(ItemStack.EMPTY);
        fixture.menu().incrementStateId();
        assertNull(predict(fixture, binding, order, 10, IPN));
    }

    @Test void planDetachesItsSortedMapAndEveryMutableStack() {
        var stack = stone(3);
        var source = new HashMap<Integer, ItemStack>(Map.of(1, ItemStack.EMPTY, 2, stack));
        var plan = new WholeStackMove.Plan(1, 3, source);
        stack.setCount(55);
        source.clear();
        assertEquals(List.of(1, 2), new ArrayList<>(plan.changes().keySet()));
        assertThrows(UnsupportedOperationException.class, () -> plan.changes().clear());
        plan.changes().get(2).setCount(44);
        assertEquals(3, plan.changes().get(2).getCount());
    }

    private static WholeStackMove.Plan assertPlan(Fixture fixture, TransferMenu binding, TransferOrder order,
                                                 long remaining, InventoryProfilesSlots.Policy policy,
                                                 int source, Map<Integer, ItemStack> expected) {
        var plan = predict(fixture, binding, order, remaining, policy);
        assertNotNull(plan);
        assertTrue(binding.matchesLive(), "Planning cannot mutate the live menu, inventory or snapshot");
        assertEquals(source, plan.source());
        assertEquals(binding.items[source].getCount(), plan.amount());
        var predicted = plan.changes();
        assertEquals(expected.keySet(), predicted.keySet());
        expected.forEach((slot, item) -> assertTrue(ItemStack.matches(item, predicted.get(slot)), "slot " + slot));
        assertFalse(fixture.menu().quickMoveStack(null, source).isEmpty(), "Vanilla moved the test fixture source");
        assertTrue(fixture.menu().getSlot(source).getItem().isEmpty());
        assertTrue(fixture.menu().getCarried().isEmpty());
        for (int i = 0; i < binding.items.length; i++) {
            assertTrue(ItemStack.matches(predicted.getOrDefault(i, binding.items[i]), fixture.menu().getSlot(i).getItem()),
                    "prediction differs from genuine vanilla quickMoveStack at slot " + i);
        }
        return plan;
    }

    private static WholeStackMove.Plan predict(Fixture fixture, TransferMenu binding, TransferOrder order, long remaining,
                                               InventoryProfilesSlots.Policy policy) {
        return WholeStackMove.predict(binding, fixture.inventory(), order, remaining, policy);
    }

    private static TransferOrder withdraw(ItemStack item, long amount) {
        return new TransferOrder(TransferOrder.Direction.WITHDRAW, -1, item, amount);
    }

    private static TransferOrder deposit(int slot, ItemStack item, long amount) {
        return new TransferOrder(TransferOrder.Direction.DEPOSIT, slot, item, amount);
    }

    private static ItemStack stone(int count) { return new ItemStack(Items.STONE, count); }

    private static InventoryProfilesSlots.Policy locked(int slot) {
        return new InventoryProfilesSlots.Policy(true, Set.of(slot));
    }

    private static Inventory inventory() { return new Inventory(null, new EntityEquipment()); }

    private record Fixture(Inventory inventory, SimpleContainer storage, AbstractContainerMenu menu) {
        static Fixture chest(int slots) {
            var inventory = WholeStackMoveTest.inventory();
            var storage = new SimpleContainer(slots);
            return new Fixture(inventory, storage, slots == 27 ? ChestMenu.threeRows(1, inventory, storage)
                    : ChestMenu.sixRows(1, inventory, storage));
        }

        static Fixture shulker() {
            var inventory = WholeStackMoveTest.inventory();
            var storage = new SimpleContainer(27);
            return new Fixture(inventory, storage, new ShulkerBoxMenu(1, inventory, storage));
        }

        TransferMenu snapshot() throws ReflectiveOperationException { return WholeStackMoveTest.snapshot(menu, storage); }
    }

    private static TransferMenu snapshot(AbstractContainerMenu menu, SimpleContainer storage) throws ReflectiveOperationException {
        int[] mapping = new int[TransferMenu.PLAYER_SLOTS];
        var items = new ArrayList<ItemStack>();
        for (int i = 0; i < menu.slots.size(); i++) {
            var slot = menu.getSlot(i);
            items.add(slot.getItem());
            if (slot.container instanceof Inventory) mapping[slot.getContainerSlot()] = i;
        }
        // Use a genuine detached vanilla menu and the regular raw-state carrier without starting a client.
        var constructor = TransferMenu.class.getDeclaredConstructor(AbstractContainerMenu.class, Screen.class,
                int.class, int[].class, int.class, List.class, ItemStack.class);
        constructor.setAccessible(true);
        return constructor.newInstance(menu, null, storage.getContainerSize(), mapping, menu.getStateId(), items, ItemStack.EMPTY);
    }
}
