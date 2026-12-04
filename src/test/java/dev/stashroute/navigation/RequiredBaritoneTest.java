package dev.stashroute.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RequiredBaritoneTest {
    @Test void fabricRequiresTheOfficialBaritoneModInsteadOfSilentlyDisablingNavigation() throws Exception {
        try (var resource = getClass().getResourceAsStream("/fabric.mod.json")) {
            assertNotNull(resource);
            var metadata = JsonParser.parseReader(new InputStreamReader(resource, StandardCharsets.UTF_8)).getAsJsonObject();
            var dependency = metadata.getAsJsonObject("depends").get("baritone");
            assertNotNull(dependency, "Fabric must refuse to load StashRoute without Baritone");
            assertEquals("1.19.0", dependency.getAsString());
        }
    }
}
