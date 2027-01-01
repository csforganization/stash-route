package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.recipe.v1.FabricRecipeAccess;
import net.fabricmc.fabric.api.recipe.v1.sync.SynchronizedRecipes;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeAccess;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;

/** Recipe sources belong to one connection. Never retain resolved stacks or tags across jobs. */
final class ExtraCraftRecipes {
    private static final System.Logger LOG = System.getLogger("StashRoute/Recipes");

    interface Lookup {
        List<CraftPlan.Recipe> forOutput(ItemIdentity output, ContextMap context, FeatureFlagSet features);
    }
    record Source(ClientPacketListener connection, Supplier<Stream<RecipeHolder<CraftingRecipe>>> lookup) {}
    record Snapshot(List<CraftPlan.Recipe> recipes, Source source, RecipeAccess access,
                    SynchronizedRecipes synchronizedRecipes, boolean limited) {
        static Snapshot disabled() { return new Snapshot(List.of(), null, null, null, false); }

        boolean valid(LocalPlayer player) {
            return access == null || player.connection.recipes() == access
                    && player.getDoLimitedCrafting() == limited && synced(access) == synchronizedRecipes
                    && (source == null || source == current && player.connection == source.connection());
        }
    }
    private static volatile Source current;
    private ExtraCraftRecipes() {}
    static void set(Source source) { current = source; }

    private static SynchronizedRecipes synced(RecipeAccess access) {
        return ((FabricRecipeAccess) access).getSynchronizedRecipes();
    }

    // Fabric registers serializers independently. A server can send one family without the other.
    record SyncedGrids(boolean shaped, boolean shapeless) {
        static SyncedGrids from(Collection<RecipeHolder<CraftingRecipe>> holders) {
            boolean shaped = false, shapeless = false;
            for (var holder : holders) {
                var recipe = holder.value();
                shaped |= recipe.getClass() == ShapedRecipe.class;
                shapeless |= recipe.getClass() == ShapelessRecipe.class;
                if (shaped && shapeless) break;
            }
            return new SyncedGrids(shaped, shapeless);
        }
        boolean complete() { return shaped && shapeless; }
        boolean needs(CraftingRecipe recipe) {
            return recipe.getClass() == ShapedRecipe.class && !shaped
                    || recipe.getClass() == ShapelessRecipe.class && !shapeless;
        }
    }

    static boolean ready(LocalPlayer player) {
        if (player.getDoLimitedCrafting()) return true;
        var recipes = synced(player.connection.recipes()).getAllOfType(RecipeType.CRAFTING);
        return SyncedGrids.from(recipes).complete() || BundledCraftRecipes.ready();
    }

    static Snapshot forJob(LocalPlayer player, ContextMap context, FeatureFlagSet features,
                           List<CraftPlan.Recipe> vanilla, Collection<ItemIdentity> targets) {
        var access = player.connection.recipes();
        var sync = synced(access);
        if (player.getDoLimitedCrafting()) return new Snapshot(vanilla, null, access, sync, true);

        var catalog = new Catalog();
        var holdersFromServer = sync.getAllOfType(RecipeType.CRAFTING);
        var grids = SyncedGrids.from(holdersFromServer);
        for (var holder : holdersFromServer) catalog.add(holder);
        var source = current;
        if (source != null && source.connection() == player.connection) {
            try (var holders = source.lookup().get()) {
                holders.forEachOrdered(catalog::add);
            } catch (RuntimeException | LinkageError failure) {
                // Keep synchronized and already collected entries. Retry on the next job.
                LOG.log(System.Logger.Level.WARNING, "JEI crafting lookup incomplete", failure);
            }
        } else source = null;

        var fallback = grids.complete() ? null : BundledCraftRecipes.lookup(player.connection.registryAccess(), grids);
        var recipes = supplement(vanilla, targets, (out, ctx, flags) -> {
            var matches = new ArrayList<CraftPlan.Recipe>();
            for (var recipe : catalog.byOutput.getOrDefault(out, List.of())) {
                var fixed = CraftRecipes.captureOrdinary(recipe, ctx, flags);
                if (fixed != null) matches.add(fixed);
            }
            if (fallback != null) matches.addAll(fallback.forOutput(out, ctx, flags));
            return matches;
        }, context, features);
        return new Snapshot(recipes, source, access, sync, false);
    }

    // Index fixed outputs once. Grid/tag expansion is lazy and only visits the job's dependency
    // graph. Bound traversal by the finite catalogue, never by the order of targets or holders.
    private static final class Catalog {
        final Map<ItemIdentity, List<CraftingRecipe>> byOutput = new HashMap<>();
        final Set<CraftingRecipe> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        void add(RecipeHolder<CraftingRecipe> holder) {
            try {
                var recipe = holder.value();
                if (!CraftRecipes.fixedGrid(recipe) || !seen.add(recipe)) return;
                // The two exact vanilla classes assemble their constant template without reading the input.
                var item = ItemIdentity.of(recipe.assemble(CraftingInput.EMPTY));
                byOutput.computeIfAbsent(item, ignored -> new ArrayList<>()).add(recipe);
            } catch (RuntimeException | LinkageError failure) {
                LOG.log(System.Logger.Level.WARNING, "Ignoring an invalid crafting holder", failure);
            }
        }
    }

    static List<CraftPlan.Recipe> supplement(List<CraftPlan.Recipe> vanilla, Collection<ItemIdentity> targets,
                                              Lookup lookup, ContextMap context, FeatureFlagSet features) {
        var known = new HashMap<ItemIdentity, List<CraftPlan.Recipe>>();
        for (var r : vanilla) known.computeIfAbsent(ItemIdentity.of(r.result()), k -> new ArrayList<>()).add(r);
        var result = new ArrayList<CraftPlan.Recipe>();
        var visited = new HashSet<ItemIdentity>();
        var pending = new ArrayDeque<ItemIdentity>();
        for (var target : targets) if (visited.add(target)) pending.addLast(target);
        while (!pending.isEmpty()) {
            var output = pending.removeFirst();
            int start = result.size();
            Set<RecipeKey> seen = new HashSet<>();
            for (var recipe : known.getOrDefault(output, List.of())) {
                if (recipe.station() != CraftStation.TABLE || seen.add(RecipeKey.of(recipe))) result.add(recipe);
            }
            // A known recipe can require ingredients we do not have. Keep every distinct alternative.
            for (var candidate : lookup.forOutput(output, context, features)) {
                if (candidate.station() == CraftStation.TABLE && output.matches(candidate.result())
                        && seen.add(RecipeKey.of(candidate))) result.add(candidate);
            }
            for (int i = start; i < result.size(); i++) {
                for (var slot : result.get(i).ingredients()) for (var stack : slot.alternatives()) {
                    var ingredient = ItemIdentity.of(stack);
                    if (visited.add(ingredient)) pending.addLast(ingredient);
                }
            }
        }
        return result.equals(vanilla) ? vanilla : List.copyOf(result);
    }

    private record Cell(int index, Set<ItemIdentity> variants) {}
    private record RecipeKey(int yield, List<Cell> cells) {
        static RecipeKey of(CraftPlan.Recipe r) {
            return new RecipeKey(r.result().getCount(), r.ingredients().stream().map(slot -> new Cell(slot.cell(),
                    Set.copyOf(slot.alternatives().stream().map(ItemIdentity::of).toList()))).toList());
        }
    }
}
