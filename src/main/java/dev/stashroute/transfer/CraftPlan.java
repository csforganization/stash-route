package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import net.minecraft.world.item.ItemStack;

/** A pure, component-exact forecast; only the READY prefix can be executed. */
public final class CraftPlan {
    private static final int MAX_DEPTH = 24;
    private static final int MAX_ACTIVE_BATCHES = 96;
    private static final int SEARCH_WORK = 24_000;
    private static final int MIXED_LOOKAHEAD_WORK = 2_000;
    private static final int DIAGNOSTIC_WORK = 8_000;

    private CraftPlan() {}

    public record Recipe(ItemStack result, List<Ingredient> ingredients, CraftStation station) {
        public Recipe(ItemStack result, List<Ingredient> ingredients) {
            this(result, ingredients, CraftStation.TABLE);
        }

        public Recipe {
            if (result.isEmpty()) throw new IllegalArgumentException("Empty crafting result");
            result = result.copy();
            ingredients = ingredients.stream().sorted(Comparator.comparingInt(Ingredient::cell)).toList();
            if (ingredients.isEmpty() || ingredients.stream().map(Ingredient::cell).distinct().count() != ingredients.size()) {
                throw new IllegalArgumentException("Expected distinct, occupied crafting cells");
            }
        }

        @Override public ItemStack result() { return result.copy(); }
    }

    public record Ingredient(int cell, List<ItemStack> alternatives) {
        public Ingredient {
            if (cell < 0 || cell >= 9 || alternatives.isEmpty()) {
                throw new IllegalArgumentException("Expected a nonempty ingredient in a 3x3 crafting grid");
            }
            alternatives = alternatives.stream().map(stack -> {
                if (stack.isEmpty()) throw new IllegalArgumentException("Empty ingredient alternative");
                return stack.copyWithCount(1);
            }).toList();
        }

        @Override public List<ItemStack> alternatives() { return alternatives.stream().map(ItemStack::copy).toList(); }
    }

    /** CYCLE describes an explored branch, not a proof that every ingredient choice is cyclic. */
    public enum State {
        READY, BLOCKED_MATERIAL, NO_RECIPE, CYCLE, LIMIT,
        /** A funded diagnostic forecast, never part of the executable prefix. */
        NOT_RUN
    }

    /** Output count is per run. Requires contains earlier, zero-based indices in Plan.steps(). */
    public record Step(ItemStack output, long runs, List<PortableCrafting.Input> inputs, State state,
                       List<Integer> requires, CraftStation station) {
        public Step(ItemStack output, long runs, List<PortableCrafting.Input> inputs, State state, List<Integer> requires) {
            this(output, runs, inputs, state, requires, CraftStation.TABLE);
        }

        public Step {
            output = output.copy();
            inputs = copyInputs(inputs);
            requires = List.copyOf(requires);
        }

        @Override public ItemStack output() { return output.copy(); }
        @Override public List<PortableCrafting.Input> inputs() { return copyInputs(inputs); }

        private static List<PortableCrafting.Input> copyInputs(List<PortableCrafting.Input> inputs) {
            return inputs.stream().map(input -> new PortableCrafting.Input(input.cell(), input.item().copy())).toList();
        }
    }

    /**
     * Supplied is the quantity covered by READY steps, not server-confirmed output. Missing is an
     * estimate for the deterministic variant choices examined, not a minimum across all recipes.
     */
    public record Plan(Map<ItemIdentity, Long> withdrawals, Map<ItemIdentity, Long> missing,
                       List<Step> steps, long supplied) {
        public Plan {
            withdrawals = Collections.unmodifiableMap(new LinkedHashMap<>(withdrawals));
            missing = Collections.unmodifiableMap(new LinkedHashMap<>(missing));
            steps = List.copyOf(steps);
        }
    }

    public static Plan plan(ItemStack target, long amount, Map<ItemIdentity, Long> warehouse,
                            Map<ItemIdentity, Long> workInventory, List<Recipe> recipes) {
        return plan(amount <= 0 || target.isEmpty() ? Map.of() : Map.of(ItemIdentity.of(target), amount),
                warehouse, workInventory, recipes);
    }

    /**
     * Targets are outstanding quantities after direct target pickup, in caller priority order.
     * Only ingredients use the input stock maps. Both executable batches and the final diagnostic
     * pass share a ledger across all targets. Diagnostic reservations never become withdrawals.
     */
    public static Plan plan(Map<ItemIdentity, Long> targets, Map<ItemIdentity, Long> warehouse,
                            Map<ItemIdentity, Long> workInventory, List<Recipe> recipes) {
        if (targets.isEmpty()) return new Plan(Map.of(), Map.of(), List.of(), 0);
        return new Solver(new Forecast(warehouse, workInventory, recipes)).plan(targets);
    }

    private enum Funding { HELD, DIRECT, RECURSIVE }

    private record Cell(int index, List<ItemIdentity> alternatives) {}
    private record Candidate(ItemStack result, List<Cell> cells, CraftStation station) {
        Candidate(Recipe recipe) {
            this(recipe.result, recipe.ingredients.stream().map(cell -> new Cell(cell.cell,
                    cell.alternatives.stream().map(ItemIdentity::of).distinct().toList()))
                    .sorted(Comparator.comparingInt(cell -> cell.alternatives.size())).toList(), recipe.station());
        }
        int yield() { return result.getCount(); }
    }
    private record Lot(long count, int producer) {}
    private record Option(ItemIdentity item, long held, long available) {
        int tier(long runs) { return held >= runs ? 0 : available >= runs ? 1 : 2; }
    }
    private record Gap(ItemIdentity item, long amount, boolean limited) {}
    private record Projection(boolean fundable, int step) {}

    /** Index one stock snapshot once. Each trial has an independent budget, ledger and rollback history. */
    static final class Forecast {
        private final Map<ItemIdentity, List<Candidate>> recipes = new HashMap<>();
        private final Map<ItemIdentity, Long> warehouse;
        private final Map<ItemIdentity, Long> work;
        private final Set<ItemIdentity> reachable = new HashSet<>();
        Forecast(Map<ItemIdentity, Long> warehouse, Map<ItemIdentity, Long> work, List<Recipe> recipes) {
            this.warehouse = Map.copyOf(warehouse);
            this.work = Map.copyOf(work);
            for (var recipe : recipes) {
                this.recipes.computeIfAbsent(ItemIdentity.of(recipe.result), key -> new ArrayList<>())
                        .add(new Candidate(recipe));
            }
            markReachable();
        }

        // This is an upper bound, not an allocation. Ignore counts and shared ingredients here.
        // A tag with 12 wood types in six slots otherwise expands to 12^6 grids before we even
        // try to fund the first slot. Only stock and recipes with a source for every cell can
        // introduce new item identities, including surplus. Unseeded cycles add nothing.
        private void markReachable() {
            warehouse.forEach((key, n) -> { if (n > 0) reachable.add(key); });
            work.forEach((key, n) -> { if (n > 0) reachable.add(key); });
            for (int depth = 0; depth < MAX_DEPTH; depth++) {
                int before = reachable.size();
                for (var entry : recipes.entrySet()) {
                    if (reachable.contains(entry.getKey())) continue;
                    recipesForOutput: for (var recipe : entry.getValue()) {
                        for (Cell cell : recipe.cells) {
                            if (Collections.disjoint(reachable, cell.alternatives)) continue recipesForOutput;
                        }
                        reachable.add(entry.getKey());
                        break;
                    }
                }
                if (before == reachable.size()) return;
            }
            // Earlier targets can leave intermediate products for later ones. If the closure
            // did not converge within the depth budget, err on the side of keeping recipes.
            reachable.addAll(recipes.keySet());
        }

        Plan trial(ItemIdentity target, long amount) {
            // Only executable steps matter to the picker. The final report runs the full diagnostic pass.
            if (amount <= 0 || !reachable.contains(target) || !recipes.containsKey(target)) {
                return new Plan(Map.of(), Map.of(), List.of(), 0);
            }
            return new Solver(this).plan(Map.of(target, amount));
        }
    }

    private static final class Solver {
        private final Map<ItemIdentity, List<Candidate>> recipes;
        private final Map<ItemIdentity, Long> warehouse;
        private final Map<ItemIdentity, Long> work;
        private final Set<ItemIdentity> reachable;
        private final Map<ItemIdentity, ArrayDeque<Lot>> produced = new HashMap<>();
        private final Map<ItemIdentity, Long> withdrawals = new LinkedHashMap<>();
        private final Map<ItemIdentity, Long> missing = new LinkedHashMap<>();
        private final List<Step> steps = new ArrayList<>();
        private final Set<ItemIdentity> path = new HashSet<>();
        // A failed attempt restores only what it touched, including the exact producer of excess.
        private final List<Runnable> undo = new ArrayList<>();
        private int budget = SEARCH_WORK;
        private int activeBatches;
        private boolean diagnostic;

        Solver(Forecast forecast) {
            recipes = forecast.recipes;
            reachable = forecast.reachable;
            warehouse = new HashMap<>(forecast.warehouse);
            work = new HashMap<>(forecast.work);
        }

        Plan plan(Map<ItemIdentity, Long> targets) {
            var gaps = new ArrayList<Gap>();
            long supplied = 0;
            for (var target : targets.entrySet()) {
                ItemIdentity item = target.getKey();
                long remaining = target.getValue();
                if (remaining <= 0) continue;
                boolean limited = false;
                try {
                    var requires = new ArrayList<Integer>();
                    remaining -= takeProduced(item, remaining, requires);
                    undo.clear();
                    while (remaining > 0) {
                        long made = makeBatch(item, remaining, 0, requires, n -> true, Funding.RECURSIVE, true);
                        if (made == 0) break;
                        remaining -= made;
                        requires.clear();
                        undo.clear();
                    }
                } catch (WorkLimit exhausted) {
                    rollback(0);
                    limited = true;
                }
                supplied = plus(supplied, target.getValue() - remaining);
                if (remaining > 0) gaps.add(new Gap(item, remaining, limited));
            }
            diagnostic = true;
            budget = DIAGNOSTIC_WORK;
            for (Gap gap : gaps) {
                int stepMark = steps.size();
                try {
                    if (gap.limited) throw WorkLimit.INSTANCE;
                    var requires = new ArrayList<Integer>();
                    long remainder = gap.amount - takeProduced(gap.item, gap.amount, requires);
                    Projection result = remainder == 0 ? new Projection(true, -1)
                            : explain(gap.item, remainder, 0, requires);
                    if (result.step < 0) {
                        if (isBlocked(requires)) {
                            addStep(gap.item.stack(), gap.amount, List.of(), State.BLOCKED_MATERIAL, requires);
                        } else {
                            // Search could not find an executable grid; do not invent a material shortage.
                            throw WorkLimit.INSTANCE;
                        }
                    }
                    if (!result.fundable) {
                        // A cycle or depth limit cannot be cured by importing the other ingredients.
                        // Keep its graph for the reporter, but don't charge later roots against this branch.
                        var failedSteps = List.copyOf(steps.subList(stepMark, steps.size()));
                        rollback(0);
                        steps.addAll(failedSteps);
                    }
                    undo.clear();
                } catch (WorkLimit exhausted) {
                    rollback(0);
                    addStep(gap.item.stack(), gap.amount, List.of(), State.LIMIT, List.of());
                    undo.clear();
                }
            }
            return new Plan(withdrawals, missing, steps, supplied);
        }

        private long makeBatch(ItemIdentity item, long amount, int depth, List<Integer> requires,
                               LongPredicate accept, Funding ceiling, boolean tryMix) {
            spend(1);
            var candidates = recipes.get(item);
            if (depth >= MAX_DEPTH || candidates == null || !reachable.contains(item) || path.contains(item)) return 0;
            if (activeBatches >= MAX_ACTIVE_BATCHES) throw WorkLimit.INSTANCE;
            activeBatches++;
            path.add(item);
            try {
                boolean variants = hasVariants(candidates);
                int mixWork = Math.min(MIXED_LOOKAHEAD_WORK, budget / 4);
                // A complete mixed batch from a cheaper tier wins over a costlier uniform batch.
                for (Funding funding : Funding.values()) {
                    if (!canTry(funding, ceiling, variants)) continue;
                    long made = tryRecipes(item, candidates, amount, 0, depth, funding, requires, accept);
                    if (made != 0) return made;
                    if (tryMix && variants && amount > 1 && mixWork > 0) {
                        int before = budget;
                        int window = mixWork / (ceiling.ordinal() - funding.ordinal() + 1);
                        if (completeMix(item, candidates, amount, depth, funding, window, requires)) return amount;
                        mixWork -= before - budget;
                    }
                }
                return tryPartial(item, candidates, amount, depth, ceiling, variants, requires, accept);
            } finally {
                path.remove(item);
                activeBatches--;
            }
        }

        private boolean completeMix(ItemIdentity item, List<Candidate> candidates, long amount, int depth,
                                    Funding ceiling, int window, List<Integer> requires) {
            int mark = undo.size();
            int edgeMark = requires.size();
            int reserve = budget - Math.min(window, budget / 4);
            budget -= reserve;
            try {
                return tryPartial(item, candidates, amount, depth, ceiling, true, requires, first ->
                        fillBatches(item, amount - first, depth, ceiling, requires, () -> true)) != 0;
            } catch (WorkLimit exhausted) {
                rollback(mark);
                requires.subList(edgeMark, requires.size()).clear();
                return false;
            } finally {
                budget += reserve;
            }
        }

        private long tryPartial(ItemIdentity item, List<Candidate> candidates, long amount, int depth,
                                Funding ceiling, boolean variants, List<Integer> requires, LongPredicate accept) {
            for (long chunk = amount / 2; chunk > 0; chunk /= 2) {
                for (Funding funding : Funding.values()) {
                    if (!canTry(funding, ceiling, variants)) continue;
                    long made = tryRecipes(item, candidates, amount, chunk, depth, funding, requires, accept);
                    if (made != 0) return made;
                }
            }
            return 0;
        }

        private static boolean hasVariants(List<Candidate> candidates) {
            return candidates.size() > 1
                    || candidates.getFirst().cells.stream().anyMatch(cell -> cell.alternatives.size() > 1);
        }

        private boolean canTry(Funding funding, Funding ceiling, boolean variants) {
            if (funding.ordinal() > ceiling.ordinal() || (!variants && funding != ceiling)) return false;
            return switch (funding) {
                case HELD -> !work.isEmpty() || !produced.isEmpty();
                case DIRECT -> !warehouse.isEmpty() || !work.isEmpty() || !produced.isEmpty();
                case RECURSIVE -> true;
            };
        }

        private long tryRecipes(ItemIdentity item, List<Candidate> candidates, long amount, long chunk,
                                int depth, Funding funding, List<Integer> requires, LongPredicate accept) {
            for (var candidate : candidates) {
                long fullRuns = ceilRuns(amount, candidate.yield());
                long runs = chunk == 0 ? fullRuns : Math.max(1, chunk / candidate.yield());
                if (chunk != 0 && runs >= fullRuns) continue;
                long made = chunk == 0 ? amount : runs * candidate.yield();
                if (tryBatch(item, candidate, runs, made, depth, funding, requires, accept)) return made;
            }
            return 0;
        }

        private boolean tryBatch(ItemIdentity item, Candidate candidate, long runs, long amount,
                                 int depth, Funding funding, List<Integer> parentRequires, LongPredicate accept) {
            int mark = undo.size();
            int edgeMark = parentRequires.size();
            var grid = new ItemIdentity[candidate.cells.size()];
            var deficits = new long[grid.length];
            var requires = new ArrayList<Integer>();
            if (select(candidate, runs, depth, funding, 0, grid, deficits, requires, () -> {
                int step = addStep(candidate.result, runs, inputs(candidate, grid), State.READY, requires, candidate.station);
                parentRequires.add(step);
                credit(item, excess(runs, amount, candidate.yield()), step);
                // The caller advances to a sibling (or another batch of this item), not a child.
                path.remove(item);
                try {
                    if (accept.test(amount)) return true;
                    // select() can retry another ingredient grid before this batch returns.
                    parentRequires.subList(edgeMark, parentRequires.size()).clear();
                    return false;
                }
                finally { path.add(item); }
            })) return true;
            rollback(mark);
            parentRequires.subList(edgeMark, parentRequires.size()).clear();
            return false;
        }

        private boolean select(Candidate candidate, long runs, int depth, Funding funding, int next,
                               ItemIdentity[] grid, long[] deficits, List<Integer> requires, BooleanSupplier accept) {
            spend(1);
            if (next == grid.length) return fill(grid, deficits, depth + 1, 0, requires, accept);
            Cell cell = candidate.cells.get(next);
            for (var option : options(cell, runs)) {
                if (option.tier(runs) > funding.ordinal()) break;
                int mark = undo.size();
                int edgeMark = requires.size();
                grid[next] = option.item;
                // Reserve fixed cells first. For a tag, fund a choice before enumerating the
                // rest of the grid: even a reachable wood family can run out after one slot.
                long left = runs - take(option.item, runs, requires);
                if (left > 0 && cell.alternatives.size() > 1) {
                    deficits[next] = 0;
                    if (fillBatches(option.item, left, depth + 1, Funding.RECURSIVE, requires,
                            () -> select(candidate, runs, depth, funding, next + 1, grid, deficits, requires, accept))) return true;
                } else {
                    deficits[next] = left;
                    if (select(candidate, runs, depth, funding, next + 1, grid, deficits, requires, accept)) return true;
                }
                rollback(mark);
                requires.subList(edgeMark, requires.size()).clear();
            }
            return false;
        }

        private boolean fill(ItemIdentity[] grid, long[] deficits, int depth, int next,
                             List<Integer> requires, BooleanSupplier accept) {
            if (next == grid.length) return accept.getAsBoolean();
            int mark = undo.size();
            int edgeMark = requires.size();
            ItemIdentity item = grid[next];
            long left = deficits[next] - take(item, deficits[next], requires);
            boolean complete = fillBatches(item, left, depth, Funding.RECURSIVE, requires,
                    () -> fill(grid, deficits, depth, next + 1, requires, accept));
            if (!complete) {
                rollback(mark);
                requires.subList(edgeMark, requires.size()).clear();
            }
            return complete;
        }

        private boolean fillBatches(ItemIdentity item, long amount, int depth, Funding ceiling,
                                    List<Integer> requires, BooleanSupplier accept) {
            return amount == 0 ? accept.getAsBoolean() : makeBatch(item, amount, depth, requires,
                    made -> fillBatches(item, amount - made, depth, ceiling, requires, accept), ceiling, false) != 0;
        }

        private Projection explain(ItemIdentity item, long amount, int depth, List<Integer> prior) {
            spend(1);
            if (depth >= MAX_DEPTH || path.contains(item)) {
                State state = depth >= MAX_DEPTH ? State.LIMIT : State.CYCLE;
                return new Projection(false, addStep(item.stack(), amount, List.of(), state, prior));
            }
            var candidates = recipes.get(item);
            if (candidates == null) {
                if (depth > 0) setCount(missing, item, plus(count(missing, item), amount));
                return new Projection(true, addStep(item.stack(), amount, List.of(), State.NO_RECIPE, prior));
            }
            path.add(item);
            try {
                for (int variant = 0; ; variant++) {
                    int mark = undo.size();
                    Projection result = explainBatch(item, amount, depth, prior, candidates.get(variant));
                    // Prefer a quantified leaf shortage over a circular/limited diagnostic route.
                    if (result.fundable || variant + 1 == candidates.size()) return result;
                    rollback(mark);
                }
            } finally {
                path.remove(item);
            }
        }

        private Projection explainBatch(ItemIdentity item, long amount, int depth, List<Integer> prior,
                                        Candidate candidate) {
            long runs = ceilRuns(amount, candidate.yield());
            var grid = new ItemIdentity[candidate.cells.size()];
            var deficits = new long[grid.length];
            var requires = new ArrayList<>(prior);
            var allocation = new ArrayList<Map<ItemIdentity, Long>>(grid.length);
            for (int i = 0; i < grid.length; i++) allocation.add(new LinkedHashMap<>());
            for (int i = 0; i < grid.length; i++) {
                long left = runs;
                while (left > 0) {
                    long assigned = reserveDirect(candidate, allocation, i, left, requires,
                            new boolean[grid.length], new HashSet<>());
                    if (assigned == 0) break;
                    left -= assigned;
                }
                deficits[i] = left;
            }
            if (!explainDeficits(candidate, allocation, deficits, depth + 1, 0, grid, requires)) {
                return new Projection(false, addStep(candidate.result, runs, List.of(), State.BLOCKED_MATERIAL, requires));
            }
            // Mixed alternatives do not describe one executable grid, even when direct stock covers them.
            boolean mixed = false;
            for (int i = 0; i < grid.length; i++) {
                var direct = allocation.get(i);
                mixed |= direct.size() > 1 || (!direct.isEmpty() && !direct.containsKey(grid[i]));
            }
            State state = isBlocked(requires) ? State.BLOCKED_MATERIAL : State.NOT_RUN;
            int step = addStep(candidate.result, runs, mixed ? List.of() : inputs(candidate, grid), state, requires, candidate.station);
            // Forecast excess remembers its producer but never enters the executable ledger.
            credit(item, excess(runs, amount, candidate.yield()), step);
            return new Projection(true, step);
        }

        private boolean explainDeficits(Candidate candidate, List<Map<ItemIdentity, Long>> allocation,
                                        long[] deficits, int depth, int cell, ItemIdentity[] grid,
                                        List<Integer> requires) {
            if (cell == grid.length) return true;
            long needed = deficits[cell];
            if (needed == 0) {
                grid[cell] = allocation.get(cell).keySet().iterator().next();
                return explainDeficits(candidate, allocation, deficits, depth, cell + 1, grid, requires);
            }
            var options = options(candidate.cells.get(cell), needed);
            for (int i = 0; i < options.size(); i++) {
                ItemIdentity item = options.get(i).item;
                int mark = undo.size();
                int edgeMark = requires.size();
                grid[cell] = item;
                long shortfall = needed - take(item, needed, requires);
                Projection child = shortfall == 0 ? new Projection(true, -1) : explain(item, shortfall, depth, List.of());
                if (child.step >= 0) requires.add(child.step);
                if (child.fundable && explainDeficits(candidate, allocation, deficits, depth, cell + 1, grid, requires)) {
                    return true;
                }
                // Keep the last failed branch for the reporter when no alternative is fundable.
                if (i + 1 < options.size()) {
                    rollback(mark);
                    requires.subList(edgeMark, requires.size()).clear();
                }
            }
            return false;
        }

        private long reserveDirect(Candidate candidate, List<Map<ItemIdentity, Long>> allocation, int cell,
                                   long limit, List<Integer> requires, boolean[] seenCells, Set<ItemIdentity> seenItems) {
            seenCells[cell] = true;
            for (var option : options(candidate.cells.get(cell), limit)) {
                ItemIdentity item = option.item;
                if (!seenItems.add(item)) continue;
                long assigned = take(item, limit, requires);
                // An augmenting path moves earlier commitments to other acceptable items if needed.
                // Only its free-stock endpoint is charged to the ledger, once and in bulk.
                for (int other = 0; assigned == 0 && other < allocation.size(); other++) {
                    if (seenCells[other]) continue;
                    var existing = allocation.get(other);
                    long held = existing.getOrDefault(item, 0L);
                    if (held == 0) continue;
                    assigned = reserveDirect(candidate, allocation, other, Math.min(limit, held), requires,
                            seenCells, seenItems);
                    if (assigned == held) existing.remove(item);
                    else if (assigned > 0) existing.put(item, held - assigned);
                }
                if (assigned > 0) {
                    allocation.get(cell).merge(item, assigned, Long::sum);
                    return assigned;
                }
            }
            return 0;
        }

        private List<Option> options(Cell cell, long runs) {
            spend(cell.alternatives.size());
            var options = new ArrayList<Option>(cell.alternatives.size());
            for (ItemIdentity item : cell.alternatives) {
                // The shortage audit must still visit absent ingredients and explain them.
                if (!diagnostic && !reachable.contains(item)) continue;
                long held = count(work, item);
                var lots = produced.get(item);
                if (lots != null) {
                    for (Lot lot : lots) {
                        spend(1);
                        held = plus(held, lot.count);
                    }
                }
                options.add(new Option(item, held, plus(held, count(warehouse, item))));
            }
            options.sort(Comparator.comparingInt((Option o) -> o.tier(runs))
                    .thenComparing(Comparator.comparingLong(Option::held).reversed())
                    .thenComparing(Comparator.comparingLong(Option::available).reversed())
                    .thenComparing(o -> !reachable.contains(o.item)));
            return options;
        }

        private long take(ItemIdentity item, long amount, List<Integer> requires) {
            if (amount == 0) return 0;
            long held = takeFrom(work, item, amount);
            long crafted = takeProduced(item, amount - held, requires);
            long stored = takeFrom(warehouse, item, amount - held - crafted);
            if (stored > 0 && !diagnostic) setCount(withdrawals, item, plus(count(withdrawals, item), stored));
            return held + crafted + stored;
        }

        private long takeFrom(Map<ItemIdentity, Long> map, ItemIdentity item, long amount) {
            long available = count(map, item);
            long taken = Math.min(amount, available);
            if (taken > 0) setCount(map, item, available - taken);
            return taken;
        }

        private long takeProduced(ItemIdentity item, long amount, List<Integer> requires) {
            var lots = produced.get(item);
            if (lots == null) return 0;
            long left = amount;
            while (left > 0 && !lots.isEmpty()) {
                spend(1);
                Lot lot = lots.removeFirst();
                long taken = Math.min(lot.count, left);
                if (taken < lot.count) lots.addFirst(new Lot(lot.count - taken, lot.producer));
                undo.add(() -> {
                    if (taken < lot.count) lots.removeFirst();
                    lots.addFirst(lot);
                });
                if (lot.producer >= 0) requires.add(lot.producer);
                left -= taken;
            }
            return amount - left;
        }

        private void credit(ItemIdentity item, long count, int step) {
            if (count == 0) return;
            var lots = produced.computeIfAbsent(item, key -> new ArrayDeque<>());
            lots.addLast(new Lot(count, step));
            undo.add(lots::removeLast);
        }

        private void setCount(Map<ItemIdentity, Long> map, ItemIdentity item, long quantity) {
            // Keep a zero entry until the transaction settles; replacing it preserves encounter order.
            Long before = map.put(item, quantity);
            undo.add(() -> {
                if (before == null) map.remove(item);
                else map.put(item, before);
            });
        }

        private void rollback(int mark) {
            for (int i = undo.size() - 1; i >= mark; i--) undo.removeLast().run();
        }

        private int addStep(ItemStack output, long runs, List<PortableCrafting.Input> inputs, State state,
                            List<Integer> requires) {
            return addStep(output, runs, inputs, state, requires, CraftStation.TABLE);
        }

        private int addStep(ItemStack output, long runs, List<PortableCrafting.Input> inputs, State state,
                            List<Integer> requires, CraftStation station) {
            int index = steps.size();
            steps.add(new Step(output, runs, inputs, state, requires.stream().distinct().sorted().toList(), station));
            undo.add(steps::removeLast);
            return index;
        }

        private boolean isBlocked(List<Integer> requires) {
            return requires.stream().anyMatch(i -> {
                State state = steps.get(i).state;
                return state != State.READY && state != State.NOT_RUN;
            });
        }

        private void spend(int work) {
            if (budget < work) throw WorkLimit.INSTANCE;
            budget -= work;
        }
    }

    private static List<PortableCrafting.Input> inputs(Candidate candidate, ItemIdentity[] grid) {
        var inputs = new ArrayList<PortableCrafting.Input>(grid.length);
        for (int i = 0; i < grid.length; i++) {
            inputs.add(new PortableCrafting.Input(candidate.cells.get(i).index, grid[i].stack()));
        }
        inputs.sort(Comparator.comparingInt(PortableCrafting.Input::cell));
        return inputs;
    }

    private static long count(Map<ItemIdentity, Long> map, ItemIdentity item) {
        return Math.max(0, map.getOrDefault(item, 0L));
    }

    private static long plus(long a, long b) { return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b; }
    private static long ceilRuns(long amount, int yield) { return (amount - 1) / yield + 1; }
    private static long excess(long runs, long amount, int yield) {
        long remainder = amount % yield;
        return runs == ceilRuns(amount, yield) && remainder != 0 ? yield - remainder : 0;
    }

    private static final class WorkLimit extends RuntimeException {
        static final WorkLimit INSTANCE = new WorkLimit();
        private WorkLimit() { super(null, null, false, false); }
    }
}
