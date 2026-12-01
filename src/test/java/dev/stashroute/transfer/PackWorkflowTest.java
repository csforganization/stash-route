package dev.stashroute.transfer;

import dev.stashroute.transfer.PackWorkflow.Leg;
import dev.stashroute.transfer.TransferController.OrderResult;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackWorkflowTest {
    private final PortableShulker.Result partialBox = new PortableShulker.Result(7, Reason.CANCELLED);
    private final List<OrderResult> partialWarehouse = List.of(new OrderResult(null, 4, Reason.COMPLETED),
            new OrderResult(null, 2, Reason.CANCELLED), new OrderResult(null, 0, Reason.NOT_ATTEMPTED));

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
