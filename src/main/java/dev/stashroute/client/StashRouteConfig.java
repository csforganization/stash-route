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
    private static final String LEGACY_BATCH_CANCEL_MIGRATED = "legacyBatchCancelBindingMigrated";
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
            var values = readObject(path);
            return new StashRouteConfig(bool(values, "fastTransfers"), bool(values, "fastCrafting"),
                    bool(values, "returnCraftSurplus"), batch(values.get("batchLimit")));
        } catch (NoSuchFileException missing) {
            return DEFAULTS;
        } catch (IOException | JsonParseException | SecurityException invalid) {
            LOG.log(System.Logger.Level.WARNING, "StashRoute preferences could not be read; using defaults", invalid);
            return DEFAULTS;
        }
    }

    private static JsonObject readObject(Path path) throws IOException {
        var attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile()) throw new IOException("Not a regular preferences file: " + path);
        byte[] bytes;
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { bytes = in.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw new IOException("Preferences file exceeds size limit: " + path);
        try {
            var document = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (document.isJsonObject()) return document.getAsJsonObject();
        } catch (JsonParseException invalid) {
            throw new IOException("Invalid preferences JSON: " + path, invalid);
        }
        throw new IOException("Expected a preferences object: " + path);
    }

    static boolean legacyBatchCancelBindingMigrationComplete() {
        return legacyBatchCancelBindingMigrationComplete(Current.path);
    }

    static boolean legacyBatchCancelBindingMigrationComplete(Path path) {
        try {
            return migrationComplete(readObject(path));
        } catch (IOException | SecurityException unavailable) {
            return false;
        }
    }

    static boolean markLegacyBatchCancelBindingMigrationComplete() {
        return markLegacyBatchCancelBindingMigrationComplete(Current.path);
    }

    static synchronized boolean markLegacyBatchCancelBindingMigrationComplete(Path path) {
        try {
            var values = readOrCreateObject(path);
            if (!migrationComplete(values)) {
                values.addProperty(LEGACY_BATCH_CANCEL_MIGRATED, true);
                writeObject(path, values);
            }
            return true;
        } catch (IOException | SecurityException failure) {
            LOG.log(System.Logger.Level.WARNING, "Could not save StashRoute key migration state", failure);
            return false;
        }
    }

    private static boolean migrationComplete(JsonObject values) {
        var value = values.get(LEGACY_BATCH_CANCEL_MIGRATED);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }

    private static JsonObject readOrCreateObject(Path path) throws IOException {
        try { return readObject(path); }
        catch (NoSuchFileException missing) { return new JsonObject(); }
    }

    static void write(Path path, StashRouteConfig config) throws IOException {
        var values = readOrCreateObject(path);
        values.addProperty("fastTransfers", config.fastTransfers());
        values.addProperty("fastCrafting", config.fastCrafting());
        values.addProperty("returnCraftSurplus", config.returnCraftSurplus());
        values.addProperty("batchLimit", config.batchLimit());
        writeObject(path, values);
    }

    private static void writeObject(Path path, JsonObject values) throws IOException {
        byte[] encoded = (JSON.toJson(values) + "\n").getBytes(StandardCharsets.UTF_8);
        if (encoded.length > MAX_BYTES) throw new IOException("Updated preferences exceed size limit");
        var parent = path.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        var temp = Files.createTempFile(parent, ".stashroute-config-", ".tmp");
        try {
            Files.write(temp, encoded);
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
