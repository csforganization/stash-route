package dev.stashroute.transfer;

import dev.stashroute.panel.ItemIdentity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.recipe.v1.sync.RecipeSynchronization;
import net.minecraft.client.ClientRecipeBook;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.item.crafting.SelectableRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;

/** Client-thread snapshot of ordinary, already synchronized crafting displays. */
public final class CraftRecipes {
    private static final int MAX_SLOT_DEPTH = 8;
    private static final System.Logger LOG = System.getLogger("StashRoute/Recipes");

    private CraftRecipes() {}

    /** Advertise support for ordinary grids through Fabric, independently of the JEI entrypoint. */
    public static void registerSync() {
        RecipeSynchronization.synchronizeRecipeSerializer(ShapedRecipe.SERIALIZER);
        RecipeSynchronization.synchronizeRecipeSerializer(ShapelessRecipe.SERIALIZER);
    }

    public static List<CraftPlan.Recipe> capture(LocalPlayer player, ClientLevel level) {
        if (player == null || level == null) return List.of();
        var context = SlotDisplayContext.fromLevel(level);
        var features = level.enabledFeatures();
        var recipes = new ArrayList<>(captureStone(level.recipeAccess().stonecutterRecipes(), context, features));
        recipes.addAll(capture(player.getRecipeBook(), context, features));
        return List.copyOf(recipes);
    }

    static ExtraCraftRecipes.Snapshot captureForJob(LocalPlayer player, ClientLevel level, java.util.Collection<ItemIdentity> targets) {
        var vanilla = capture(player, level);
        return ExtraCraftRecipes.forJob(player, SlotDisplayContext.fromLevel(level), level.enabledFeatures(), vanilla, targets);
    }

    static List<CraftPlan.Recipe> capture(ClientRecipeBook book, ContextMap context, FeatureFlagSet features) {
        return book.getCollections().stream()
                .flatMap(collection -> collection.getRecipes().stream())
                // Collection traversal is not ordered by server display id.
                .sorted(Comparator.comparingInt(entry -> entry.id().index()))
                .map(entry -> captureEntry(entry, context, features))
                .filter(Objects::nonNull)
                .toList();
    }

    static List<CraftPlan.Recipe> captureStone(SelectableRecipe.SingleInputSet<StonecutterRecipe> recipes,
                                               ContextMap context, FeatureFlagSet features) {
        var result = new ArrayList<CraftPlan.Recipe>();
        for (var entry : recipes.entries()) {
            var output = stoneOutput(entry.recipe().optionDisplay(), context, features);
            if (output.isEmpty()) continue;
            var alternatives = entry.input().items().map(holder -> new ItemStack(holder.value()))
                    .filter(stack -> !stack.isEmpty() && stack.getItem().isEnabled(features) && entry.input().test(stack)).toList();
            if (alternatives.isEmpty()) continue;
            result.add(new CraftPlan.Recipe(output, List.of(new CraftPlan.Ingredient(0, alternatives)), CraftStation.STONECUTTER));
        }
        return List.copyOf(result);
    }

    static ItemStack stoneOutput(SlotDisplay display, ContextMap context, FeatureFlagSet features) {
        if (!(display instanceof SlotDisplay.ItemStackSlotDisplay || display instanceof SlotDisplay.ItemSlotDisplay)
                || !display.isEnabled(features)) return ItemStack.EMPTY;
        var stacks = display.resolveForStacks(context);
        if (stacks.size() != 1) return ItemStack.EMPTY;
        var item = stacks.getFirst();
        return item.getCount() <= item.getMaxStackSize() ? item : ItemStack.EMPTY;
    }

    private static CraftPlan.Recipe captureEntry(RecipeDisplayEntry entry, ContextMap context, FeatureFlagSet features) {
        // 26.2 omits placement requirements from the recipe-book packet for special recipes.
        try {
            return captureDisplay(entry.display(), entry.craftingRequirements().orElse(List.of()), context, features);
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Ignoring invalid recipe book display " + entry.id(), failure);
            return null;
        }
    }

    /** JEI can also expose special/custom/preview-only recipes. Only standard fixed grids are executable. */
    static CraftPlan.Recipe captureOrdinary(CraftingRecipe recipe, ContextMap context, FeatureFlagSet features) {
        try {
            if (!fixedGrid(recipe) || recipe.isSpecial() || recipe.placementInfo().isImpossibleToPlace()) return null;
            var displays = recipe.display();
            return displays.size() == 1 ? captureDisplay(displays.getFirst(), recipe.placementInfo().ingredients(), context, features) : null;
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Ignoring an invalid crafting grid", failure);
            return null;
        }
    }

    static boolean fixedGrid(CraftingRecipe recipe) {
        return recipe != null && (recipe.getClass() == ShapedRecipe.class || recipe.getClass() == ShapelessRecipe.class);
    }

    private static CraftPlan.Recipe captureDisplay(RecipeDisplay display, List<Ingredient> requirements,
                                                    ContextMap context, FeatureFlagSet features) {
        if (requirements.isEmpty() || requirements.size() > 9) return null;
        if (!(display.craftingStation() instanceof SlotDisplay.ItemSlotDisplay station)
                || station.item().value() != Items.CRAFTING_TABLE
                || !(display.result() instanceof SlotDisplay.ItemStackSlotDisplay
                        || display.result() instanceof SlotDisplay.ItemSlotDisplay)
                || !display.result().isEnabled(features)) return null;

        final List<SlotDisplay> slots;
        final int width;
        if (display instanceof ShapedCraftingRecipeDisplay shaped) {
            width = shaped.width();
            int height = shaped.height();
            slots = shaped.ingredients();
            if (width < 1 || width > 3 || height < 1 || height > 3 || slots.size() != width * height) return null;
        } else if (display instanceof ShapelessCraftingRecipeDisplay shapeless) {
            slots = shapeless.ingredients();
            width = 3;
            if (slots.isEmpty() || slots.size() > 9) return null;
        } else {
            return null;
        }

        var ingredients = new ArrayList<CraftPlan.Ingredient>();
        // A tag can legitimately span hundreds of modded items. Bound nested display work by
        // the live registry rather than rejecting a tag or the last cell of a broad grid.
        int alternativesLimit = BuiltInRegistries.ITEM.size();
        for (int i = 0; i < slots.size(); i++) {
            SlotDisplay slot = slots.get(i);
            if (slot == SlotDisplay.Empty.INSTANCE && display instanceof ShapedCraftingRecipeDisplay) continue;
            if (!plainInput(slot, 0, new int[]{2 * alternativesLimit + 1})) return null;
            List<ItemStack> stacks = slot.resolveForStacks(context);
            if (stacks.isEmpty() || stacks.size() > alternativesLimit) return null;
            if (ingredients.size() >= requirements.size()) return null;
            var requirement = requirements.get(ingredients.size());
            var alternatives = stacks.stream().filter(stack -> usable(stack, slot, requirement, features))
                    .map(ItemIdentity::of).distinct().map(ItemIdentity::stack).toList();
            if (alternatives.isEmpty()) return null;
            ingredients.add(new CraftPlan.Ingredient(3 * (i / width) + i % width, alternatives));
        }
        List<ItemStack> results = display.result().resolveForStacks(context);
        if (ingredients.size() != requirements.size() || results.size() != 1 || results.getFirst().isEmpty()) return null;
        return new CraftPlan.Recipe(results.getFirst(), ingredients);
    }

    private static boolean usable(ItemStack stack, SlotDisplay slot, Ingredient requirement, FeatureFlagSet features) {
        if (stack.isEmpty() || stack.getCount() != 1 || !stack.getItem().isEnabled(features)
                || !requirement.test(stack)) return false;
        var remainder = stack.getItem().getCraftingRemainder();
        if (remainder == null) return true;
        if (!declaresRemainder(slot, stack)) return false;
        var returned = remainder.create();
        return !returned.isEmpty() && returned.getCount() == 1 && returned.getItem().isEnabled(features)
                && VanillaItemClicks.pickup(returned);
    }

    private static boolean declaresRemainder(SlotDisplay slot, ItemStack stack) {
        return switch (slot) {
            // Since 26.3 even a singleton ingredient can be encoded as a direct holder set.
            // Its validated item determines the fixed container returned by a standard grid.
            case SlotDisplay.TagSlotDisplay ignored -> true;
            case SlotDisplay.WithRemainder wrapped -> wrapped.input() instanceof SlotDisplay.ItemSlotDisplay item
                    && stack.is(item.item());
            case SlotDisplay.Composite composite -> composite.contents().stream().anyMatch(s -> declaresRemainder(s, stack));
            default -> false;
        };
    }

    private static boolean plainInput(SlotDisplay display, int depth, int[] budget) {
        if (depth >= MAX_SLOT_DEPTH || --budget[0] < 0) return false;
        return switch (display) {
            case SlotDisplay.ItemSlotDisplay ignored -> true;
            case SlotDisplay.ItemStackSlotDisplay ignored -> true;
            case SlotDisplay.TagSlotDisplay ignored -> true;
            case SlotDisplay.Composite composite -> !composite.contents().isEmpty()
                    && composite.contents().stream().allMatch(child -> plainInput(child, depth + 1, budget));
            case SlotDisplay.WithRemainder wrapped -> wrapped.input() instanceof SlotDisplay.ItemSlotDisplay item
                    && wrapped.remainder() instanceof SlotDisplay.ItemStackSlotDisplay result
                    && result.stack().equals(item.item().value().getCraftingRemainder());
            // Dynamic and informational demos are never executable, even inside a composite.
            default -> false;
        };
    }
}
