package dev.stashroute.transfer;

import dev.stashroute.transfer.PackWorkflow.Leg;
import dev.stashroute.transfer.TransferController.OrderResult;
import dev.stashroute.transfer.TransferController.Reason;
import dev.stashroute.storage.VanillaTestBootstrap;
import java.util.List;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackWorkflowTest {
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
        var grouped = PackWorkflow.unpackTasks(piles, List.of(9), true, ignored -> true);
        assertEquals(1, grouped.size());
        assertEquals(9, grouped.getFirst().stagingSlot());
        assertEquals(64, grouped.getFirst().amount());
        assertEquals(20, first.getCount());
        var ordinary = PackWorkflow.unpackTasks(piles, List.of(9), false, ignored -> true);
        assertEquals(20, ordinary.getFirst().amount());
    }

    @Test void fastUnpackNeverOverfillsAStageOrStagesRejectedTypes() {
        var blocked = iron(64);
        blocked.set(DataComponents.CUSTOM_NAME, Component.literal("blocked"));
        var tasks = PackWorkflow.unpackTasks(List.of(blocked, iron(45), iron(30), iron(10)),
                List.of(9, 10), true, stack -> !stack.has(DataComponents.CUSTOM_NAME));
        assertEquals(List.of(55, 30), tasks.stream().map(PortableShulker.Task::amount).toList());
        assertEquals(List.of(9, 10), tasks.stream().map(PortableShulker.Task::stagingSlot).toList());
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
