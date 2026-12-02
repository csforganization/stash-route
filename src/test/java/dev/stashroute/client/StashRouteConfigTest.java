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

    @Test void savingAndReplacingPreservesIndependentSettings() throws Exception {
        var path = temp.resolve("stashroute.json");
        var options = new StashRouteConfig(false, true, false, 18);
        StashRouteConfig.write(path, options);
        assertEquals(options, StashRouteConfig.load(path));
        StashRouteConfig.write(path, StashRouteConfig.DEFAULTS);
        assertEquals(StashRouteConfig.DEFAULTS, StashRouteConfig.load(path));
    }
}
