package dev.stashroute.transfer;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import java.util.List;
import java.util.Objects;

/** Invoked by Fabric JEI's jei_mod_plugin entrypoint only; no JEI classes are loaded in a plain client. */
public final class StashRouteJeiPlugin implements IModPlugin {
    private static final int MAX_HOLDERS_PER_OUTPUT = 32;
    private IJeiRuntime runtime;

    @Override public Identifier getPluginUid() { return Identifier.fromNamespaceAndPath("stashroute", "crafting"); }

    @Override public void onRuntimeAvailable(IJeiRuntime runtime) {
        this.runtime = runtime;
        bind();
    }

    // JEI 31.24 calls this hook on in-place refresh. Earlier 26.x lines use unavailable/available instead.
    public void onRuntimeRefreshed() { bind(); }

    @Override public void onRuntimeUnavailable() {
        runtime = null;
        ExtraCraftRecipes.set(null);
    }

    private void bind() {
        var connection = Minecraft.getInstance().getConnection();
        var bound = runtime;
        if (connection == null || bound == null) {
            ExtraCraftRecipes.set(null);
            return;
        }
        ExtraCraftRecipes.set(new ExtraCraftRecipes.Source(connection, (output, context, features) -> {
            var focus = bound.getJeiHelpers().getFocusFactory().createFocus(
                    RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, output.stack());
            // The public crafting category supplies actual holders, not a guessed display grid.
            // Use its visible results (never includeHidden); do not claim unsupported machines.
            try (var holders = bound.getRecipeManager().createRecipeLookup(RecipeTypes.CRAFTING)
                    .limitFocus(List.of(focus)).get()) {
                return holders.limit(MAX_HOLDERS_PER_OUTPUT)
                        .map(holder -> CraftRecipes.captureOrdinary(holder.value(), context, features))
                        .filter(Objects::nonNull).toList();
            }
        }));
    }
}
