package dev.stashroute.transfer;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.stashroute.panel.ItemIdentity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import org.slf4j.LoggerFactory;

/** Compare one large client request with an independent enumeration of the server's fixed grids. */
public final class RecipeCoverageProbe {
    private RecipeCoverageProbe() {}
    private record Grid(ItemIdentity result, int count, Map<Integer, Set<ItemIdentity>> cells) {}

    public static void check(ClientGameTestContext ctx, TestServerContext server, boolean jei) {
        var expected = server.computeOnServer(s -> {
            var grids = new HashMap<Grid, String>();
            var context = SlotDisplayContext.fromLevel(s.overworld());
            for (var holder : s.getRecipeManager().getRecipes()) {
                if (!(holder.value() instanceof CraftingRecipe r)
                        || r.getClass() != ShapedRecipe.class && r.getClass() != ShapelessRecipe.class
                        || r.isSpecial() || r.placementInfo().isImpossibleToPlace()) continue;
                var info = r.placementInfo();
                int width = r instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
                var cells = new HashMap<Integer, Set<ItemIdentity>>();
                for (int i = 0; i < info.slotsToIngredientIndex().size(); i++) {
                    int index = info.slotsToIngredientIndex().getInt(i);
                    if (index == PlacementInfo.EMPTY_SLOT) continue;
                    var ingredient = info.ingredients().get(index);
                    var options = new HashSet<ItemIdentity>();
                    for (var item : ingredient.items().toList()) {
                        var stack = new ItemStack(item.value());
                        if (ingredient.test(stack)) options.add(ItemIdentity.of(stack));
                    }
                    // Component-constrained choices such as a water bottle need a concrete stack.
                    // Keep independent item enumeration too, so a broken display cannot hide a tag.
                    for (var stack : ingredient.display().resolveForStacks(context)) {
                        if (!stack.isEmpty() && ingredient.test(stack)) options.add(ItemIdentity.of(stack));
                    }
                    cells.put(i / width * 3 + i % width, options);
                }
                var output = r.assemble(CraftingInput.EMPTY);
                grids.put(new Grid(ItemIdentity.of(output), output.getCount(), cells), holder.id().identifier().toString());
            }
            return grids;
        });
        var targets = expected.keySet().stream().map(Grid::result).distinct().toList();
        if (targets.size() < 500) throw new AssertionError("Expected a full crafting catalogue, got " + targets.size());
        ctx.waitFor(c -> ExtraCraftRecipes.ready(c.player) && (jei || BundledCraftRecipes.ready()), 300);
        ctx.runOnClient(c -> {
            if (c.player.getDoLimitedCrafting()) throw new AssertionError("unrestricted control required");
            var snapshot = CraftRecipes.captureForJob(c.player, c.level, targets);
            if ((snapshot.source() != null) != jei) throw new AssertionError("Unexpected JEI binding");
            verify("combined", snapshot.recipes(), expected);
            var context = SlotDisplayContext.fromLevel(c.level);
            var features = c.level.enabledFeatures();
            var synced = snapshot.synchronizedRecipes().getAllOfType(RecipeType.CRAFTING);
            verify("Fabric", synced.stream().map(holder -> CraftRecipes.captureOrdinary(holder.value(), context, features))
                    .filter(java.util.Objects::nonNull).toList(), expected);
            int visible = 0;
            if (jei) {
                // The synchronized catalogue could otherwise hide a completely broken JEI entrypoint.
                try (var stream = snapshot.source().lookup().get()) {
                    visible = (int) stream.filter(holder -> CraftRecipes.fixedGrid(holder.value())).count();
                }
                if (visible < 500) throw new AssertionError("Incomplete JEI crafting catalogue: " + visible);
            } else {
                // Test the no-sync path on each release, independent of the integrated server.
                checkConditions(c.getConnection().registryAccess());
                var lookup = BundledCraftRecipes.lookup(c.getConnection().registryAccess(),
                        new ExtraCraftRecipes.SyncedGrids(false, false));
                var bundled = new ArrayList<CraftPlan.Recipe>();
                for (var target : targets) bundled.addAll(lookup.forOutput(target, context, features));
                verify("bundled", bundled, expected);
            }
            LoggerFactory.getLogger("stashroute-release-smoke").info(
                    "STASHROUTE_CATALOGUE_PASS jei={} outputs={} grids={} missing=0 bundled={} visibleJei={}",
                    jei, targets.size(), expected.size(), !jei, visible);
        });
    }

    private static void checkConditions(HolderLookup.Provider registries) {
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        var json = new JsonObject();
        for (boolean expected : new boolean[]{true, false}) {
            var condition = ResourceConditions.allModsLoaded(expected ? "stashroute" : "stashroute_missing_fixture");
            json.add(ResourceConditions.CONDITIONS_KEY, ResourceCondition.LIST_CODEC.encodeStart(ops,
                    List.of(ResourceConditions.alwaysTrue(), condition)).getOrThrow());
            if (BundledCraftRecipes.enabled(json, ops, registries) != expected) {
                throw new AssertionError("Incorrect Fabric recipe condition: " + json);
            }
        }
        var invalid = new JsonObject();
        invalid.addProperty("condition", "stashroute:missing_condition");
        json.add(ResourceConditions.CONDITIONS_KEY, invalid);
        if (BundledCraftRecipes.enabled(json, ops, registries)) throw new AssertionError("Unknown condition was accepted");
    }

    private static void verify(String source, List<CraftPlan.Recipe> recipes, Map<Grid, String> expected) {
        var actual = new HashSet<Grid>();
        for (var r : recipes) {
            if (r.station() != CraftStation.TABLE) continue;
            var cells = new HashMap<Integer, Set<ItemIdentity>>();
            for (var input : r.ingredients()) cells.put(input.cell(), input.alternatives().stream()
                    .map(ItemIdentity::of).collect(Collectors.toSet()));
            actual.add(new Grid(ItemIdentity.of(r.result()), r.result().getCount(), cells));
        }
        var missing = expected.entrySet().stream().filter(e -> !actual.contains(e.getKey())).map(Map.Entry::getValue).sorted().toList();
        if (!missing.isEmpty()) throw new AssertionError(source + " missing " + missing.size() + " of " + expected.size()
                + " server grids " + missing.stream().limit(15).toList());
    }
}
