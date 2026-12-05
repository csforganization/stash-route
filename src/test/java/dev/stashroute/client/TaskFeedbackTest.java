package dev.stashroute.client;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.PreparationMessages;
import dev.stashroute.panel.ProjectionRequest;
import dev.stashroute.panel.TransferOrder;
import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.VanillaTestBootstrap;
import dev.stashroute.transfer.PackWorkflow.Summary;
import dev.stashroute.transfer.TransferController.OrderResult;
import dev.stashroute.transfer.TransferController.Phase;
import dev.stashroute.transfer.TransferController.Reason;
import dev.stashroute.transfer.TransferController.ScanFailure;
import dev.stashroute.transfer.TransferController.ScanStatus;
import dev.stashroute.transfer.TransferController.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TaskFeedbackTest {
    private final List<Component> popups = new ArrayList<>();
    private final List<Component> diagnostics = new ArrayList<>();
    private final TaskFeedback feedback = new TaskFeedback(popups::add, diagnostics::add);
    private final Component cancel = Component.literal("F8");

    @Test void runProgressUsesLatestCountsAndEndsBeforeNotifying() {
        var ref = new AtomicReference<TaskFeedback>();
        var feedback = new TaskFeedback(message -> {
            assertNull(ref.get().progress());
            popups.add(message);
        }, diagnostics::add);
        ref.set(feedback);
        feedback.begin();
        feedback.update(active(4), null, false, 0, 0, cancel);
        assertArrayEquals(new Object[]{1, 2, 4L, 10L}, translation(feedback.progress().headline()).getArgs());
        feedback.update(active(7), null, false, 0, 0, cancel);
        assertEquals(7L, translation(feedback.progress().headline()).getArgs()[2]);
        assertEquals(cancel, translation(feedback.progress().hint()).getArgs()[1]);
        assertTrue(popups.isEmpty());
        feedback.finishTransfer(finished(Reason.CANCELLED, false), null, List.of());
        assertNull(feedback.progress());
        assertEquals(1, popups.size());
        assertTrue(hasKey(popups.getFirst(), "stashroute.reason.cancelled"));
    }

    @Test void immediateIdenticalRunsEachNotifyOnce() {
        var cancelled = finished(Reason.CANCELLED, false);
        for (int i = 1; i <= 2; i++) {
            feedback.begin();
            feedback.finishTransfer(cancelled, null, List.of());
            feedback.finishTransfer(cancelled, null, List.of());
            assertEquals(i, popups.size());
        }
        assertFalse(feedback.pending());
    }

    @Test void partialScanSummarizesOnceButLogsFailureCoordinates() {
        var key = new ContainerKey(new BlockPos(12, 64, -9), null, Identifier.withDefaultNamespace("chest"));
        var scan = new ScanStatus(6, 2, 1, 3, List.of(new ScanFailure(key, Reason.TARGET_CHANGED)));
        feedback.begin();
        feedback.update(active(0), scan, false, 0, 0, cancel);
        assertArrayEquals(new Object[]{2, 6, 1}, translation(feedback.progress().headline()).getArgs());
        feedback.finishTransfer(finished(Reason.CANCELLED, false), scan, List.of());
        assertEquals(1, popups.size());
        var summary = translation(popups.getFirst());
        assertEquals("stashroute.scan.result", summary.getKey());
        assertEquals(List.of(2, 1, 3), List.of(summary.getArgs()).subList(0, 3));
        var failures = diagnostics.stream().filter(c -> hasKey(c, "stashroute.scan.failure")).toList();
        assertEquals(1, failures.size());
        assertEquals(List.of(12, 64, -9), List.of(translation(failures.getFirst()).getArgs()).subList(0, 3));
    }

    @Test void transferSummaryCountsCompletedOrdersButLogsEachOrder() {
        VanillaTestBootstrap.initialize();
        var take = new TransferOrder(TransferOrder.Direction.WITHDRAW, -1, Items.DIAMOND.getDefaultInstance(), 10);
        feedback.begin();
        feedback.finishTransfer(finished(Reason.NO_STOCK, true), null,
                List.of(new OrderResult(take, 10, Reason.COMPLETED), new OrderResult(take, 1, Reason.NO_STOCK)));
        assertEquals(1, popups.size());
        var summary = translation(popups.getFirst());
        assertEquals(List.of(1L, 2), List.of(summary.getArgs()).subList(0, 2));
        assertTrue(hasKey(popups.getFirst(), "stashroute.recovery_short"));
        assertEquals(2, diagnostics.stream().filter(c -> hasKey(c, "stashroute.result_order")).count());
    }

    @Test void packOverridesInnerTransferAndRetainsStagingAndRecoveryInOnePopup() {
        feedback.begin();
        var inner = finished(Reason.COMPLETED, false);
        feedback.update(inner, null, true, 3, 10, cancel);
        assertArrayEquals(new Object[]{3L, 10L}, translation(feedback.progress().headline()).getArgs());
        feedback.finishPack(new Summary(true, 3, 10, 2, Reason.CANCELLED), true);
        feedback.finishTransfer(inner, null, List.of());
        assertNull(feedback.progress());
        assertEquals(1, popups.size());
        assertTrue(hasKey(popups.getFirst(), "stashroute.pack.staged"));
        assertTrue(hasKey(popups.getFirst(), "stashroute.recovery_short"));
        assertTrue(hasKey(popups.getFirst(), "stashroute.reason.cancelled"));
    }

    @Test void preparationToastSharesReportSummaryAndPreservesDetailLogs() {
        VanillaTestBootstrap.initialize();
        var target = ItemIdentity.of(Items.DIAMOND.getDefaultInstance());
        var raw = ItemIdentity.of(Items.STONE.getDefaultInstance());
        var value = new PreparationResult(new ProjectionRequest("qa", java.util.Map.of(target, 5L), false, true), java.util.Map.of(),
                java.util.Map.of(raw, 3L), List.of(new PreparationResult.Step(raw, 1, 3L, 0, PreparationResult.StepState.NO_RECIPE, List.of()),
                new PreparationResult.Step(target, 5, 1L, 0, PreparationResult.StepState.BLOCKED_MATERIAL, List.of(0))),
                java.util.Map.of(), java.util.Map.of(), java.util.Map.of(), Reason.NONE, false, PreparationResult.Issue.STOCK, Reason.NO_STOCK, false);
        feedback.begin();
        feedback.finishPreparation(value);
        feedback.finishPreparation(value);
        assertEquals(1, popups.size());
        var message = popups.getFirst();
        assertEquals(PreparationMessages.summary(value).getContents(), message.getContents());
        assertTrue(hasKey(message, "stashroute.prepare.advice.material"));
        assertTrue(hasKey(message, "stashroute.prepare.report_hint"));
        assertTrue(diagnostics.stream().anyMatch(c -> hasKey(c, "stashroute.prepare.log_target")));
        assertTrue(diagnostics.stream().anyMatch(c -> hasKey(c, "stashroute.prepare.log_raw")));
    }

    private static Status active(long confirmed) {
        return new Status(true, Phase.TRANSFERRING, 1, 2, confirmed, 10, Reason.NONE, false);
    }

    private static Status finished(Reason reason, boolean recovery) {
        return new Status(false, Phase.FINISHED, 2, 2, 0, 10, reason, recovery);
    }

    private static TranslatableContents translation(Component component) {
        return assertInstanceOf(TranslatableContents.class, component.getContents());
    }

    private static boolean hasKey(Component component, String key) {
        if (component.getContents() instanceof TranslatableContents content) {
            if (content.getKey().equals(key)) return true;
            for (Object arg : content.getArgs()) {
                if (arg instanceof Component child && hasKey(child, key)) return true;
            }
        }
        return component.getSiblings().stream().anyMatch(child -> hasKey(child, key));
    }
}
