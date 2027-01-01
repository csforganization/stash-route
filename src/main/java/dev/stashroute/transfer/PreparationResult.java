package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import java.util.Collections;
import java.util.HashSet;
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
    public enum StepState { DONE, PARTIAL, NOT_RUN, BLOCKED_MATERIAL, NO_RECIPE, RESTRICTED, CYCLE, LIMIT }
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

    public enum StockProblem { DIRECT_SHORTAGE, TARGET_RECIPE, LIMITED_CRAFTING, MATERIAL, PLAN_LIMIT, UNRESOLVED }

    /** Interpret only an ordinary stock outcome. A NO_RECIPE dependency means an ingredient
     * cannot be synthesized, not that the requested finished item lacks a recipe. The final
     * audit places dependency indices before their consumers and quantifies material leaves
     * separately in missingRaw. Do not turn mixed or incomplete evidence into a single cause. */
    public StockProblem stockProblem() {
        var left = outstanding().keySet();
        if (issue != Issue.STOCK || recovery || surplusUncertain || left.isEmpty()
                || cause != TransferController.Reason.NONE && cause != TransferController.Reason.NO_STOCK) {
            return StockProblem.UNRESOLVED;
        }
        if (!request.craft()) return StockProblem.DIRECT_SHORTAGE;
        var dependencies = new HashSet<Integer>();
        boolean limited = false;
        for (int i = 0; i < crafting.size(); i++) {
            var step = crafting.get(i);
            if (step.state() == StepState.CYCLE) return StockProblem.UNRESOLVED;
            if (step.state() == StepState.LIMIT) limited = true;
            for (int j : step.requires()) {
                if (j < 0 || j >= i) return StockProblem.UNRESOLVED;
                dependencies.add(j);
            }
        }
        if (limited) return StockProblem.PLAN_LIMIT;
        var noRecipeRoots = new HashSet<ItemIdentity>();
        var restrictedRoots = new HashSet<ItemIdentity>();
        var blockedRoots = new HashSet<ItemIdentity>();
        for (int i = 0; i < crafting.size(); i++) {
            var step = crafting.get(i);
            if (dependencies.contains(i) || !left.contains(step.output())) continue;
            if (step.state() == StepState.RESTRICTED) restrictedRoots.add(step.output());
            if (step.state() == StepState.NO_RECIPE) noRecipeRoots.add(step.output());
            if (step.state() == StepState.BLOCKED_MATERIAL) blockedRoots.add(step.output());
        }
        if (missingRaw.isEmpty() && blockedRoots.isEmpty() && restrictedRoots.containsAll(left)) {
            return StockProblem.LIMITED_CRAFTING;
        }
        if (missingRaw.isEmpty() && blockedRoots.isEmpty() && noRecipeRoots.containsAll(left)) {
            return StockProblem.TARGET_RECIPE;
        }
        if (!missingRaw.isEmpty() && noRecipeRoots.isEmpty() && blockedRoots.containsAll(left)) {
            return StockProblem.MATERIAL;
        }
        return StockProblem.UNRESOLVED;
    }

    private static <T> Map<T, Long> frozen(Map<T, Long> counts) {
        return Collections.unmodifiableMap(new LinkedHashMap<>(counts));
    }
}
