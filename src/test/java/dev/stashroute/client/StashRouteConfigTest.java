package dev.stashroute.client;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StashRouteConfigTest {
    @TempDir Path temp;

    @Test void defaultsApplyToMissingFileAndMissingFields() throws Exception {
        var path = temp.resolve("stashroute.json");
        assertEquals(new StashRouteConfig(true, true, true, 36), StashRouteConfig.load(path));
        Files.writeString(path, "{\"fastCrafting\":false,\"batchLimit\":1}");
        assertEquals(new StashRouteConfig(true, false, true, 36), StashRouteConfig.load(path));
    }

    @Test void savingPreservesForeignFieldsAndRefusesToReplaceUnreadablePreferences() throws Exception {
        var path = temp.resolve("stashroute.json");
        Files.writeString(path, "{\"future\":{\"custom\":42}}");
        StashRouteConfig.write(path, StashRouteConfig.DEFAULTS);
        var saved = com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        assertEquals(42, saved.getAsJsonObject("future").get("custom").getAsInt());
        for (String invalid : java.util.List.of("not an object", "{", " ".repeat(16 * 1024 + 1))) {
            Files.writeString(path, invalid);
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                    () -> StashRouteConfig.write(path, StashRouteConfig.DEFAULTS));
            assertEquals(invalid, Files.readString(path));
        }
    }

    @Test void savingAndReplacingPreservesIndependentSettings() throws Exception {
        var path = temp.resolve("stashroute.json");
        var options = new StashRouteConfig(false, true, false, 18);
        StashRouteConfig.write(path, options);
        assertEquals(options, StashRouteConfig.load(path));
        StashRouteConfig.write(path, StashRouteConfig.DEFAULTS);
        assertEquals(StashRouteConfig.DEFAULTS, StashRouteConfig.load(path));
    }

    @Test void legacyBatchKeyMigrationIsMarkedOnceWithoutClobberingPreferences() throws Exception {
        var path = temp.resolve("stashroute.json");
        Files.writeString(path, "{\"fastTransfers\":false,\"futureField\":42}");
        assertEquals(false, StashRouteConfig.legacyBatchCancelBindingMigrationComplete(path));
        assertEquals(true, StashRouteConfig.markLegacyBatchCancelBindingMigrationComplete(path));
        var saved = com.google.gson.JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        assertEquals(false, saved.get("fastTransfers").getAsBoolean());
        assertEquals(42, saved.get("futureField").getAsInt());
        assertEquals(true, saved.get("legacyBatchCancelBindingMigrated").getAsBoolean());
        assertEquals(true, StashRouteConfig.legacyBatchCancelBindingMigrationComplete(path));
        assertEquals(true, StashRouteConfig.markLegacyBatchCancelBindingMigrationComplete(path));
    }

    @Test void migrationRefusesToReplaceAnUnreadablePreferencesFile() throws Exception {
        var path = temp.resolve("stashroute.json");
        Files.writeString(path, "{");
        assertEquals(false, StashRouteConfig.legacyBatchCancelBindingMigrationComplete(path));
        assertEquals(false, StashRouteConfig.markLegacyBatchCancelBindingMigrationComplete(path));
        assertEquals("{", Files.readString(path));
    }
}
