package dev.stashroute.transfer;

import dev.stashroute.panel.PackRequest;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.transfer.PackWorkflow.Leg;
import dev.stashroute.transfer.TransferController.OrderResult;
import dev.stashroute.transfer.TransferController.Reason;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackWorkflowTest {
    private static final ContainerKey CHEST = new ContainerKey(BlockPos.ZERO, null, Identifier.withDefaultNamespace("chest"));
    private final PortableShulker.Result partialBox = new PortableShulker.Result(7, Reason.CANCELLED);
    private final List<OrderResult> partialWarehouse = List.of(new OrderResult(null, 4, Reason.COMPLETED),
            new OrderResult(null, 2, Reason.CANCELLED), new OrderResult(null, 0, Reason.NOT_ATTEMPTED));

    @BeforeAll static void bootstrap() {
        VanillaTestBootstrap.initialize();
        var holder = BuiltInRegistries.ITEM.get(BuiltInRegistries.ITEM.getKey(Items.IRON_INGOT)).orElseThrow();
        if (!holder.areComponentsBound()) holder.bindComponents(DataComponentMap.builder().set(DataComponents.MAX_STACK_SIZE, 64).build());
    }

    @Test void packingAlignsWithPartialDestinationWithoutLosingVolume() {
        var box = List.of(iron(34), ItemStack.EMPTY, ItemStack.EMPTY);
        assertEquals(30, PackWorkflow.packingAmount(iron(1), box, 94, 2, true));
        assertEquals(64, PackWorkflow.packingAmount(iron(1), box, 95, 2, true));
        assertEquals(64, PackWorkflow.packingAmount(iron(1), box, 94, 2, false));
    }

    @Test void fastUnpackSharesOneStageAcrossWholePartialPiles() {
        var first = iron(20);
        var incompatible = iron(20);
        incompatible.set(DataComponents.CUSTOM_NAME, Component.literal("personal"));
        var piles = List.of(first, incompatible, iron(24), iron(20), iron(4));
        var grouped = PackWorkflow.unpackTasks(piles, List.of(9), true, ItemStack::getCount);
        assertEquals(1, grouped.size());
        assertEquals(9, grouped.getFirst().stagingSlot());
        assertEquals(64, grouped.getFirst().amount());
        assertEquals(20, first.getCount());
        var ordinary = PackWorkflow.unpackTasks(piles, List.of(9), false, ItemStack::getCount);
        assertEquals(20, ordinary.getFirst().amount());
    }

    @Test void fastUnpackNeverOverfillsAStageOrStagesRejectedTypes() {
        var blocked = iron(64);
        blocked.set(DataComponents.CUSTOM_NAME, Component.literal("blocked"));
        var tasks = PackWorkflow.unpackTasks(List.of(blocked, iron(45), iron(30), iron(10)),
                List.of(9, 10), true, stack -> stack.has(DataComponents.CUSTOM_NAME) ? 0 : stack.getCount());
        assertEquals(List.of(55, 30), tasks.stream().map(PortableShulker.Task::amount).toList());
        assertEquals(List.of(9, 10), tasks.stream().map(PortableShulker.Task::stagingSlot).toList());
    }

    @Test void fullOrUnknownRequiresRefreshBeforeTakingAnything() {
        var accept = new Rule(Rule.Mode.BLACKLIST, Set.of(), 0);
        var reject = new Rule(Rule.Mode.WHITELIST, Set.of(), 0);
        var full = new StoredContainer(accept, List.of(iron(64)), 1);
        var unknown = new StoredContainer(accept, null, 0);
        var unrelated = new StoredContainer(reject, List.of(ItemStack.EMPTY), 1);
        for (var entry : List.of(full, unknown, unrelated)) {
            var capacity = new UnpackCapacity(Map.of(CHEST, entry), Rule.CategoryMembership.NONE);
            assertTrue(PackWorkflow.unpackTasks(List.of(iron(10)), List.of(9), true, capacity::reserve).isEmpty());
            assertEquals(entry == unrelated ? Set.of() : Set.of(CHEST), capacity.toRefresh(Set.of()));
            assertTrue(capacity.toRefresh(Set.of(CHEST)).isEmpty());
        }
    }

    @Test void refreshedSpaceLimitsCombinedAndSeparatePilesToWhatActuallyFits() {
        var afterHopper = new StoredContainer(new Rule(Rule.Mode.BLACKLIST, Set.of(), 0), List.of(iron(59)), 2);
        for (boolean fast : List.of(false, true)) {
            var capacity = new UnpackCapacity(Map.of(CHEST, afterHopper), Rule.CategoryMembership.NONE);
            var tasks = PackWorkflow.unpackTasks(List.of(iron(3), iron(7), iron(1)), List.of(9, 10), fast, capacity::reserve);
            assertEquals(fast ? List.of(5) : List.of(3, 2), tasks.stream().map(PortableShulker.Task::amount).toList());
            assertTrue(capacity.toRefresh(Set.of()).isEmpty());
            assertEquals(59, afterHopper.slots().getFirst().getCount());
        }
    }

    @Test void oneEmptySlotCannotBePromisedToTwoDifferentComponents() {
        var empty = new StoredContainer(new Rule(Rule.Mode.BLACKLIST, Set.of(), 0), List.of(ItemStack.EMPTY), 1);
        var capacity = new UnpackCapacity(Map.of(CHEST, empty), Rule.CategoryMembership.NONE);
        var named = iron(4);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("personal"));
        var tasks = PackWorkflow.unpackTasks(List.of(iron(2), named, iron(4)), List.of(9, 10), true, capacity::reserve);
        assertEquals(List.of(6), tasks.stream().map(PortableShulker.Task::amount).toList());
    }

    @Test void lockedBoxIsProtectedEvenWhenStagingSlotsAreFree() {
        var request = new PackRequest(false, List.of(), List.of(new PackRequest.Box(12, new ItemStack(Items.SHULKER_BOX))));
        assertTrue(PackWorkflow.lockedBox(request, Set.of(12)));
        assertFalse(PackWorkflow.lockedBox(request, Set.of(9)));
    }

    private static ItemStack iron(int count) {
        var stack = new ItemStack(Items.IRON_INGOT, count);
        stack.set(DataComponents.MAX_STACK_SIZE, 64);
        return stack;
    }

    @Test void cancellationPreservesConfirmedDestinationMoves() {
        assertEquals(7, PackWorkflow.confirmedFinalMoves(Leg.FILL_BOX, partialBox, List.of()));
        assertEquals(6, PackWorkflow.confirmedFinalMoves(Leg.DEPOSIT, null, partialWarehouse));
    }

    @Test void intermediateStagingAndReturnDoNotCountAsDestinationMoves() {
        assertEquals(0, PackWorkflow.confirmedFinalMoves(Leg.TAKE_STOCK, null, partialWarehouse));
        assertEquals(0, PackWorkflow.confirmedFinalMoves(Leg.TAKE_BOX, partialBox, List.of()));
        assertEquals(0, PackWorkflow.confirmedFinalMoves(Leg.RETURN, partialBox, List.of()));
    }
}
