package dev.stashroute.transfer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.stashroute.compat.GameDataAccess;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.item.crafting.CraftingRecipe;

/**
 * A remote server can allow manual crafting but send no Fabric grids. Index only the game's
 * built-in data and installed mods' standard JSON, never a save or a server pack.
 * File IO runs once off-thread. Resolve tags and components against the current connection.
 */
final class BundledCraftRecipes {
    private static final System.Logger LOG = System.getLogger("StashRoute/Recipes");
    private static final int MAX_BYTES = 1 << 20;
    private static final CompletableFuture<Map<Identifier, List<JsonObject>>> INDEX =
            CompletableFuture.supplyAsync(BundledCraftRecipes::load).exceptionally(failure -> {
                LOG.log(System.Logger.Level.WARNING, "Bundled crafting recipes unavailable", failure);
                return Map.of();
            });

    private BundledCraftRecipes() {}

    static boolean ready() { return INDEX.isDone(); }

    static ExtraCraftRecipes.Lookup lookup(HolderLookup.Provider registries, ExtraCraftRecipes.SyncedGrids synced) {
        var index = INDEX.getNow(Map.of());
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        return (output, context, features) -> {
            var id = BuiltInRegistries.ITEM.getKey(output.itemType());
            var matches = new ArrayList<CraftPlan.Recipe>();
            for (var json : index.getOrDefault(id, List.of())) {
                try {
                    if (!enabled(json, ops, registries)) continue;
                    // A missing tag, component or registry entry invalidates just this variant.
                    var parsed = GameDataAccess.recipeCodec().parse(ops, json).result().orElse(null);
                    if (parsed instanceof CraftingRecipe recipe && synced.needs(recipe)) {
                        var fixed = CraftRecipes.captureOrdinary(recipe, context, features);
                        if (fixed != null && output.matches(fixed.result())) matches.add(fixed);
                    }
                } catch (RuntimeException | LinkageError failure) {
                    LOG.log(System.Logger.Level.WARNING, "Invalid bundled crafting recipe for " + id, failure);
                }
            }
            return matches;
        };
    }

    // Only evaluate recognized conditions for a requested candidate on the game thread.
    // A disabled or unrecognized condition must never turn into an unconditional recipe.
    static boolean enabled(JsonObject json, DynamicOps<JsonElement> ops, HolderLookup.Provider registries) {
        var conditions = json.get(ResourceConditions.CONDITIONS_KEY);
        return conditions == null || ResourceCondition.CONDITION_CODEC.parse(ops, conditions).result()
                .filter(condition -> GameDataAccess.testCondition(condition, registries)).isPresent();
    }

    private static Map<Identifier, List<JsonObject>> load() {
        Map<Identifier, List<JsonObject>> index = new HashMap<>();
        try {
            ServerPacksSource.createVanillaPackSource().listRawPaths(PackType.SERVER_DATA,
                    Identifier.withDefaultNamespace("recipe"), path -> readDirectory(index, path));
        } catch (RuntimeException | LinkageError failure) {
            LOG.log(System.Logger.Level.WARNING, "Built-in crafting recipes unavailable", failure);
        }
        for (var mod : FabricLoader.getInstance().getAllMods()) {
            if (mod.getMetadata().getId().equals("minecraft")) continue;
            try {
                for (var root : mod.getRootPaths()) {
                    var data = root.resolve("data");
                    if (!Files.isDirectory(data, LinkOption.NOFOLLOW_LINKS)) continue;
                    try (var namespaces = Files.list(data)) {
                        namespaces.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).sorted()
                                .forEach(path -> readDirectory(index, path.resolve("recipe")));
                    }
                }
            } catch (IOException | RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Could not index recipes for " + mod.getMetadata().getId(), failure);
            }
        }
        return index;
    }

    private static void readDirectory(Map<Identifier, List<JsonObject>> index, Path dir) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) return;
        try (var files = Files.walk(dir)) {
            files.filter(f -> f.toString().endsWith(".json") && Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS))
                    .sorted().forEach(file -> read(index, file));
        } catch (IOException | RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Could not read bundled crafting directory", failure);
        }
    }

    private static void read(Map<Identifier, List<JsonObject>> index, Path file) {
        try (var stream = Files.newInputStream(file)) {
            var bytes = stream.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) return;
            var json = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!json.has("type") || !json.has("result")
                    || json.has("neoforge:conditions") || json.has("conditions")) return;
            var type = Identifier.tryParse(json.get("type").getAsString());
            if (type == null || !type.getNamespace().equals("minecraft")
                    || !type.getPath().equals("crafting_shaped") && !type.getPath().equals("crafting_shapeless")) return;
            var result = json.get("result");
            var value = result.isJsonObject() ? result.getAsJsonObject().get("id") : result;
            if (value == null || !value.isJsonPrimitive()) return;
            var id = Identifier.tryParse(value.getAsString());
            if (id != null) index.computeIfAbsent(id, ignored -> new ArrayList<>()).add(json);
        } catch (IOException | RuntimeException malformed) {
            LOG.log(System.Logger.Level.DEBUG, "Could not read a bundled recipe", malformed);
        }
    }
}
