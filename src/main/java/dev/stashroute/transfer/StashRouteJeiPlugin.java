package dev.stashroute.transfer;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Invoked by Fabric JEI's jei_mod_plugin entrypoint only; no JEI classes are loaded in a plain client. */
public final class StashRouteJeiPlugin implements IModPlugin {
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
        // Use the public visible crafting catalogue. A focus index can omit component variants
        // or modded outputs. Do not search hidden holders or treat machine previews as grids.
        ExtraCraftRecipes.set(new ExtraCraftRecipes.Source(connection,
                () -> bound.getRecipeManager().createRecipeLookup(RecipeTypes.CRAFTING).get()));
    }
}
