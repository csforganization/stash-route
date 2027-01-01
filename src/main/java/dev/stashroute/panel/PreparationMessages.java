package dev.stashroute.panel;

import dev.stashroute.transfer.PreparationResult;
import dev.stashroute.transfer.TransferController.Reason;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/** Shared wording for the preparation toast and report; never replans or consults live inventory. */
public final class PreparationMessages {
    private PreparationMessages() {}

    public static Component summary(PreparationResult result) {
        long stored = result.stored().values().stream().mapToLong(Long::longValue).sum();
        long requested = result.request().targets().values().stream().mapToLong(Long::longValue).sum();
        String issue = result.issue().name().toLowerCase(Locale.ROOT);
        if (result.issue() == PreparationResult.Issue.STOPPED || result.issue() == PreparationResult.Issue.RETURN_FAILED) {
            if (result.cause() != Reason.NONE) {
                return label("result." + issue + "_reason", stored, requested, reason(result.cause()));
            }
        }
        if (result.recovery() || result.surplusUncertain()) return label("result.recovery", stored, requested);
        if (result.issue() != PreparationResult.Issue.STOCK) return label("result." + issue, stored, requested);
        if (result.cause() != Reason.NO_STOCK && result.cause() != Reason.NONE) {
            return label("result.stopped_reason", stored, requested, reason(result.cause()));
        }
        return switch (result.stockProblem()) {
            case LIMITED_CRAFTING -> label("result.limited_crafting", stored, requested,
                    result.outstanding().keySet().iterator().next().stack().getHoverName());
            case TARGET_RECIPE -> label("result.no_recipe", stored, requested,
                    result.outstanding().keySet().iterator().next().stack().getHoverName());
            case MATERIAL -> {
                var raw = result.missingRaw().entrySet().iterator().next();
                yield label("result.missing_material", stored, requested, raw.getKey().stack().getHoverName(), raw.getValue());
            }
            case DIRECT_SHORTAGE -> {
                var item = result.outstanding().entrySet().iterator().next();
                yield label("result.direct_shortage", stored, requested, item.getKey().stack().getHoverName(), item.getValue());
            }
            case PLAN_LIMIT -> label("result.plan_limit", stored, requested);
            case UNRESOLVED -> label("result.plan_unresolved", stored, requested);
        };
    }

    /** Recovery instructions and cause details are displayed separately; never recommend a retry then. */
    public static Component advice(PreparationResult result) {
        if (result.recovery() || result.surplusUncertain() || result.cause() != Reason.NONE && result.cause() != Reason.NO_STOCK) return null;
        return switch (result.issue()) {
            case STOCK -> label(switch (result.stockProblem()) {
                case TARGET_RECIPE -> "advice.recipe";
                case LIMITED_CRAFTING -> "advice.limited_crafting";
                case MATERIAL -> "advice.material";
                case DIRECT_SHORTAGE -> "advice.direct";
                case PLAN_LIMIT -> "advice.plan_limit";
                case UNRESOLVED -> "advice.plan";
            });
            case EMPTY_BOXES -> label("advice.empty_boxes");
            case NOT_PACKABLE -> label("advice.not_packable");
            default -> null;
        };
    }

    private static Component reason(Reason cause) {
        return Component.translatable("stashroute.reason." + cause.name().toLowerCase(Locale.ROOT));
    }
    private static Component label(String suffix, Object... args) {
        return Component.translatable("stashroute.prepare." + suffix, args);
    }
}
