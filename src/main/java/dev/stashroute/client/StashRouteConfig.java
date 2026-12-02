package dev.stashroute.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;

/** Client preferences only. Warehouse data and per-task consent are stored separately. */
public record StashRouteConfig(boolean fastTransfers, boolean fastCrafting, boolean returnCraftSurplus, int batchLimit) {
    public static final int MIN_BATCH = 2, MAX_BATCH = 36;
    public static final StashRouteConfig DEFAULTS = new StashRouteConfig(true, true, true, MAX_BATCH);
    private static final int MAX_BYTES = 16 * 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static final System.Logger LOG = System.getLogger(StashRouteConfig.class.getName());

    public StashRouteConfig {
        if (batchLimit < MIN_BATCH || batchLimit > MAX_BATCH) batchLimit = MAX_BATCH;
    }

    public static StashRouteConfig get() { return Current.value; }

    static synchronized boolean save(StashRouteConfig candidate) {
        try {
            write(Current.path, candidate);
            Current.value = candidate;
            return true;
        } catch (IOException | SecurityException failure) {
            LOG.log(System.Logger.Level.WARNING, "Could not save StashRoute preferences", failure);
            return false;
        }
    }

    private static final class Current {
        private static final Path path = FabricLoader.getInstance().getConfigDir().resolve("stashroute.json");
        private static volatile StashRouteConfig value = load(path);
    }

    static StashRouteConfig load(Path path) {
        try {
            if (!Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) return DEFAULTS;
            byte[] bytes;
            try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { bytes = in.readNBytes(MAX_BYTES + 1); }
            if (bytes.length > MAX_BYTES) return DEFAULTS;
            var document = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (!document.isJsonObject()) return DEFAULTS;
            var values = document.getAsJsonObject();
            return new StashRouteConfig(bool(values, "fastTransfers"), bool(values, "fastCrafting"),
                    bool(values, "returnCraftSurplus"), batch(values.get("batchLimit")));
        } catch (NoSuchFileException missing) {
            return DEFAULTS;
        } catch (IOException | JsonParseException | SecurityException invalid) {
            LOG.log(System.Logger.Level.WARNING, "StashRoute preferences could not be read; using defaults", invalid);
            return DEFAULTS;
        }
    }

    static void write(Path path, StashRouteConfig config) throws IOException {
        var values = new JsonObject();
        values.addProperty("fastTransfers", config.fastTransfers());
        values.addProperty("fastCrafting", config.fastCrafting());
        values.addProperty("returnCraftSurplus", config.returnCraftSurplus());
        values.addProperty("batchLimit", config.batchLimit());
        var parent = path.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        var temp = Files.createTempFile(parent, ".stashroute-config-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(values) + "\n", StandardCharsets.UTF_8);
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static boolean bool(JsonObject values, String key) {
        var value = values.get(key);
        return value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean() || value.getAsBoolean();
    }

    private static int batch(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return MAX_BATCH;
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException invalid) {
            return MAX_BATCH;
        }
    }
}
