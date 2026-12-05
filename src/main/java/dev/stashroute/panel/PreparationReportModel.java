package dev.stashroute.panel;

import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.TransferController.Reason;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Read-only presentation of a completed report; carried items or surplus never credit target progress. */
record PreparationReportModel(BigInteger returned, BigInteger requested, List<Entry> entries) {
    enum Tone { SECTION, SUCCESS, WARNING, FAILURE, ADVICE, ITEM, NOTE }
    record Entry(Component text, Tone tone, ItemStack icon) {}

    static PreparationReportModel from(PreparationResult result) {
        var rows = new ArrayList<Entry>();
        boolean complete = result.issue() == PreparationResult.Issue.COMPLETE;
        add(rows, PreparationMessages.summary(result), complete ? Tone.SUCCESS : Tone.FAILURE);
        if (result.recovery()) add(rows, Component.translatable("stashroute.recovery"), Tone.WARNING);
        if (result.surplusUncertain()) add(rows, label("surplus_uncertain"), Tone.WARNING);
        var advice = PreparationMessages.advice(result);
        if (advice != null) add(rows, label("report_advice", advice), Tone.ADVICE);
        if (!result.request().name().isBlank()) add(rows, Component.literal(result.request().name()), Tone.NOTE);
        group(rows, "outstanding", result.outstanding(), "none", Tone.WARNING);
        group(rows, "report_stored", result.stored(), null, Tone.SUCCESS);
        group(rows, "surplus_stored", result.surplusStored(), null, Tone.ITEM);
        group(rows, "surplus_carried", result.surplusCarried(), null, Tone.WARNING);
        if (result.surplusCause() != Reason.NONE) add(rows, label("surplus_reason", reason(result.surplusCause())), Tone.WARNING);
        group(rows, "carried", result.carried(), null, Tone.WARNING);
        if (result.request().craft()) {
            group(rows, "raw", result.missingRaw(), "no_raw_confirmed", Tone.WARNING);
            add(rows, label("stack"), Tone.SECTION);
            if (result.crafting().isEmpty()) add(rows, label("none"), Tone.NOTE);
            for (int i = 0; i < result.crafting().size(); i++) {
                var step = result.crafting().get(i);
                var item = step.output().stack();
                var status = label("step." + step.state().name().toLowerCase(Locale.ROOT));
                var tone = switch (step.state()) {
                    case DONE -> Tone.SUCCESS;
                    case PARTIAL -> Tone.WARNING;
                    case NOT_RUN -> Tone.NOTE;
                    default -> Tone.FAILURE;
                };
                rows.add(new Entry(label("step_detail", i + 1, item.getHoverName(),
                        BigInteger.valueOf(step.yield()).multiply(BigInteger.valueOf(step.runs())).toString(),
                        status, step.confirmed(), step.runs()), tone, item));
                if (!step.requires().isEmpty()) {
                    var deps = step.requires().stream().map(id -> "#" + (id + 1)).collect(Collectors.joining(", "));
                    add(rows, label("requires", deps), Tone.NOTE);
                }
            }
        }
        if (result.issue() == PreparationResult.Issue.EMPTY_BOXES || result.issue() == PreparationResult.Issue.STOCK
                && result.stockProblem() != PreparationResult.StockProblem.TARGET_RECIPE) {
            add(rows, label("cache_hint"), Tone.NOTE);
        }
        return new PreparationReportModel(total(result.stored()), total(result.request().targets()), List.copyOf(rows));
    }

    int filledPixels(int width) {
        if (width <= 0 || requested.signum() <= 0 || returned.signum() <= 0) return 0;
        return returned.min(requested).multiply(BigInteger.valueOf(width)).divide(requested).intValue();
    }

    private static BigInteger total(Map<ItemIdentity, Long> counts) {
        return counts.values().stream().map(BigInteger::valueOf).reduce(BigInteger.ZERO, BigInteger::add);
    }
    private static Component reason(Reason reason) {
        return Component.translatable("stashroute.reason." + reason.name().toLowerCase(Locale.ROOT));
    }
    private static Component label(String key, Object... args) { return PreparationScreen.label(key, args); }
    private static void add(List<Entry> rows, Component text, Tone tone) { rows.add(new Entry(text, tone, ItemStack.EMPTY)); }
    private static void group(List<Entry> rows, String title, Map<ItemIdentity, Long> items, String emptyLabel, Tone tone) {
        if (items.isEmpty() && emptyLabel == null) return;
        add(rows, label(title), Tone.SECTION);
        if (items.isEmpty()) add(rows, label(emptyLabel), Tone.NOTE);
        items.forEach((identity, count) -> {
            var item = identity.stack();
            rows.add(new Entry(item.getHoverName().copy().append(" ×" + count), tone, item));
        });
    }
}
