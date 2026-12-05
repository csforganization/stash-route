package dev.stashroute.client;

import dev.stashroute.transfer.PackWorkflow.Summary;
import dev.stashroute.panel.PreparationMessages;
import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.TransferController.OrderResult;
import dev.stashroute.transfer.TransferController.Phase;
import dev.stashroute.transfer.TransferController.Reason;
import dev.stashroute.transfer.TransferController.ScanStatus;
import dev.stashroute.transfer.TransferController.Status;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Presentation for one accepted top-level task; never writes to the chat or action bar. */
final class TaskFeedback {
    record Progress(Component headline, Component hint) {}

    private final Consumer<Component> popup;
    private final Consumer<Component> diagnostic;
    private boolean pending;
    private Progress progress;

    TaskFeedback(Consumer<Component> popup, Consumer<Component> diagnostic) {
        this.popup = popup;
        this.diagnostic = diagnostic;
    }

    void begin() {
        pending = true;
        progress = null;
    }

    boolean pending() { return pending; }
    Progress progress() { return progress; }

    void update(Status status, ScanStatus scan, boolean packing, long moved, long requested, Component cancelKey) {
        if (!pending || !packing && !status.active()) return;
        Component headline;
        Component phase = localized("phase", status.phase());
        if (packing) {
            headline = text("pack.progress", moved, requested);
            if (!status.active()) phase = text("pack.active");
        } else if (scan != null) {
            headline = text("scan.progress", scan.scanned(), scan.total(), scan.failed());
        } else {
            headline = text("progress", status.orderIndex(), status.orderCount(), status.confirmed(), status.requested());
        }
        progress = new Progress(headline, text("progress_hint", phase, cancelKey));
    }

    void updateFind(Status status, Component cancelKey) {
        if (!pending || !status.active()) return;
        progress = new Progress(text("held.find_progress"), text("progress_hint", localized("phase", status.phase()), cancelKey));
    }

    void finishFind(Status status) {
        if (status.phase() != Phase.FINISHED || !consumeTask()) return;
        var message = status.reason() == Reason.COMPLETED ? text("held.find_opened")
                : text("held.find_failed", localized("reason", status.reason()));
        finish(message, status.manualRecovery());
    }

    void finishTransfer(Status status, ScanStatus scan, List<OrderResult> results) {
        if (status.phase() != Phase.FINISHED || !consumeTask()) return;
        Component reason = localized("reason", status.reason());
        MutableComponent summary;
        if (scan != null) {
            summary = text("scan.result", scan.scanned(), scan.failed(), scan.remaining(), reason);
            for (var failure : scan.failures()) {
                var pos = failure.key().first();
                diagnostic.accept(text("scan.failure", pos.getX(), pos.getY(), pos.getZ(), localized("reason", failure.reason())));
            }
        } else {
            long completed = results.stream().filter(result -> result.reason() == Reason.COMPLETED).count();
            summary = text("result", completed, status.orderCount(), reason);
            for (var result : results) {
                var order = result.order();
                diagnostic.accept(text("result_order", localized("direction", order.direction()), order.item().getHoverName(),
                        result.confirmed(), order.amount(), localized("reason", result.reason())));
            }
        }
        finish(summary, status.manualRecovery());
    }

    void finishPack(Summary summary, boolean recovery) {
        if (!consumeTask()) return;
        var message = text(summary.packing() ? "pack.result" : "pack.unpack_result", summary.moved(), summary.requested(),
                localized("reason", summary.reason()));
        if (summary.staged() > 0) {
            var staged = text("pack.staged", summary.staged());
            message.append("\n").append(staged);
        }
        finish(message, recovery);
    }

    void updatePreparation(long stored, long requested, Status status, Component cancelKey) {
        if (!pending) return;
        Component phase = status.active() ? localized("phase", status.phase()) : text("prepare.active");
        progress = new Progress(text("prepare.progress", stored, requested), text("progress_hint", phase, cancelKey));
    }

    void finishPreparation(PreparationResult value) {
        if (!consumeTask()) return;
        var summary = PreparationMessages.summary(value).copy();
        var advice = PreparationMessages.advice(value);
        if (advice != null) summary.append("\n").append(advice);
        if (value.cause() != Reason.NONE && value.cause() != Reason.NO_STOCK) {
            diagnostic.accept(text("prepare.detail", localized("reason", value.cause())));
        }
        value.outstanding().forEach((item, count) -> diagnostic.accept(text("prepare.log_target", item.stack().getHoverName(), count)));
        value.missingRaw().forEach((item, count) -> diagnostic.accept(text("prepare.log_raw", item.stack().getHoverName(), count)));
        value.surplusStored().forEach((item, count) -> diagnostic.accept(text("prepare.log_surplus_stored", item.stack().getHoverName(), count)));
        value.surplusCarried().forEach((item, count) -> diagnostic.accept(text("prepare.log_surplus_carried", item.stack().getHoverName(), count)));
        if (value.surplusCause() != Reason.NONE) diagnostic.accept(text("prepare.surplus_reason", localized("reason", value.surplusCause())));
        if (value.surplusUncertain()) summary.append("\n").append(text("prepare.surplus_uncertain"));
        else if (!value.surplusCarried().isEmpty()) summary.append("\n").append(text("prepare.surplus_left_hint"));
        finish(summary.append("\n").append(text("prepare.report_hint")), value.recovery());
    }

    private boolean consumeTask() {
        if (!pending) return false;
        pending = false;
        progress = null;
        return true;
    }

    private void finish(MutableComponent summary, boolean recovery) {
        if (recovery) {
            summary.append("\n").append(text("recovery_short"));
            diagnostic.accept(text("recovery"));
        }
        notify(summary);
    }

    void notify(Component message) {
        diagnostic.accept(message);
        popup.accept(message);
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("stashroute." + key, args);
    }

    private static Component localized(String group, Enum<?> value) {
        return text(group + "." + value.name().toLowerCase(Locale.ROOT));
    }
}
