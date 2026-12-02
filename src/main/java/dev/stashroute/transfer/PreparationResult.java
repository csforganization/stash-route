package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Report values kept apart from the movement engines. Only a confirmed deposited box satisfies demand. */
public record PreparationResult(ProjectionRequest request, Map<ItemIdentity, Long> stored,
                                Map<ItemIdentity, Long> missingRaw, List<Step> crafting,
                                Map<ItemIdentity, Long> carried, Map<ItemIdentity, Long> surplusStored,
                                Map<ItemIdentity, Long> surplusCarried, TransferController.Reason surplusCause,
                                boolean surplusUncertain, Issue issue, TransferController.Reason cause, boolean recovery) {
    public enum Issue { COMPLETE, STOCK, EMPTY_BOXES, RETURN_FAILED, NOT_PACKABLE, STOPPED }
    public enum StepState { DONE, PARTIAL, NOT_RUN, BLOCKED_MATERIAL, NO_RECIPE, CYCLE, LIMIT }
    public record Step(ItemIdentity output, int yield, long runs, long confirmed, StepState state, List<Integer> requires) {
        public Step { requires = List.copyOf(requires); }
    }

    public PreparationResult {
        stored = frozen(stored);
        missingRaw = frozen(missingRaw);
        carried = frozen(carried);
        surplusStored = frozen(surplusStored);
        surplusCarried = frozen(surplusCarried);
        crafting = List.copyOf(crafting);
    }

    public Map<ItemIdentity, Long> outstanding() {
        var counts = new LinkedHashMap<ItemIdentity, Long>();
        request.targets().forEach((key, amount) -> {
            long left = amount - stored.getOrDefault(key, 0L);
            if (left > 0) counts.put(key, left);
        });
        return frozen(counts);
    }

    private static <T> Map<T, Long> frozen(Map<T, Long> counts) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }
}
