package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.flag.FeatureFlagSet;

/** The job owns its snapshot. Only the optional JEI entrypoint installs a lookup; this class has no JEI types. */
final class ExtraCraftRecipes {
    private static final int MAX_OUTPUTS = 128, MAX_VARIANTS = 16, MAX_ADDITIONS = 256;
    private static final System.Logger LOG = System.getLogger("StashRoute/Recipes");

    interface Lookup {
        List<CraftPlan.Recipe> forOutput(ItemIdentity output, ContextMap context, FeatureFlagSet features);
    }
    record Source(ClientPacketListener connection, Lookup lookup) {}
    record Snapshot(List<CraftPlan.Recipe> recipes, Source source) {
        boolean valid(LocalPlayer player) {
            return source == null || source == current && player.connection == source.connection()
                    && !player.getDoLimitedCrafting();
        }
    }
    private static volatile Source current;
    private ExtraCraftRecipes() {}
    static void set(Source source) { current = source; }

    static Snapshot forJob(LocalPlayer player, ContextMap context, FeatureFlagSet features,
                           List<CraftPlan.Recipe> vanilla, Collection<ItemIdentity> targets) {
        var source = current;
        if (source == null || player.getDoLimitedCrafting() || source.connection() != player.connection) {
            return new Snapshot(vanilla, null);
        }
        try {
            var recipes = supplement(vanilla, targets, source.lookup(), context, features);
            return new Snapshot(recipes, recipes == vanilla ? null : source);
        } catch (RuntimeException | LinkageError failure) {
            // Discard this partial snapshot. A transient lookup error must not disable JEI for
            // every later job on this connection. An incompatible API needs a new binding.
            if (failure instanceof LinkageError && current == source) current = null;
            LOG.log(System.Logger.Level.WARNING, "JEI recipe lookup unavailable; using the synchronized recipe book", failure);
            return new Snapshot(vanilla, null);
        }
    }

    // Prefer already synchronized recipes. For missing outputs, ask JEI only about the requested
    // items and their reachable ingredients. Never scan all JEI categories or retain stacks across jobs.
    static List<CraftPlan.Recipe> supplement(List<CraftPlan.Recipe> vanilla, Collection<ItemIdentity> targets,
                                              Lookup lookup, ContextMap context, FeatureFlagSet features) {
        var known = new HashMap<ItemIdentity, List<CraftPlan.Recipe>>();
        for (var r : vanilla) known.computeIfAbsent(ItemIdentity.of(r.result()), k -> new ArrayList<>()).add(r);
        var additions = new ArrayList<CraftPlan.Recipe>();
        var visited = new HashSet<ItemIdentity>();
        var pending = new ArrayDeque<ItemIdentity>();
        for (var target : targets) {
            if (visited.size() >= MAX_OUTPUTS) break;
            if (visited.add(target)) pending.addLast(target);
        }
        while (!pending.isEmpty() && additions.size() < MAX_ADDITIONS) {
            var output = pending.removeFirst();
            // The game synchronizes cutting options independently of the crafting book.
            // A cutting option alone cannot serve a job that only has a crafting table.
            List<CraftPlan.Recipe> variants = known.getOrDefault(output, List.of());
            if (variants.stream().noneMatch(r -> r.station() == CraftStation.TABLE)) {
                var tables = new ArrayList<CraftPlan.Recipe>();
                Set<RecipeKey> seen = new HashSet<>();
                for (var candidate : lookup.forOutput(output, context, features)) {
                    if (!output.matches(candidate.result()) || candidate.station() != CraftStation.TABLE) continue;
                    if (!seen.add(RecipeKey.of(candidate))) continue;
                    tables.add(candidate);
                    additions.add(candidate);
                    if (tables.size() == MAX_VARIANTS || additions.size() == MAX_ADDITIONS) break;
                }
                tables.addAll(variants);
                variants = tables;
            }
            for (var variant : variants.subList(0, Math.min(variants.size(), MAX_VARIANTS))) {
                if (visited.size() >= MAX_OUTPUTS) break;
                for (var slot : variant.ingredients()) for (var stack : slot.alternatives()) {
                    if (visited.size() >= MAX_OUTPUTS) break;
                    var ingredient = ItemIdentity.of(stack);
                    if (visited.add(ingredient)) pending.addLast(ingredient);
                }
            }
        }
        if (additions.isEmpty()) return vanilla;
        var all = new ArrayList<>(vanilla);
        all.addAll(additions);
        return List.copyOf(all);
    }

    // All candidates in a focus already have the same output identity and station. Only yield
    // and per-cell component-exact alternatives can distinguish executable variants.
    private record Cell(int index, Set<ItemIdentity> variants) {}
    private record RecipeKey(int yield, List<Cell> cells) {
        static RecipeKey of(CraftPlan.Recipe r) {
            return new RecipeKey(r.result().getCount(), r.ingredients().stream().map(slot -> new Cell(slot.cell(),
                    Set.copyOf(slot.alternatives().stream().map(ItemIdentity::of).toList()))).toList());
        }
    }
}
