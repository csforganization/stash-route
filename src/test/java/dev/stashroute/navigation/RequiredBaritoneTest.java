package dev.stashroute.navigation;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import org.junit.jupiter.api.Test;

class RequiredBaritoneTest {
    @Test void fabricRequiresTheBaritoneLineForTheActualGameAndTestJar() throws Exception {
        var game = json(getClass().getResource("/version.json")).get("id").getAsString();
        var expected = switch (game) {
            case "26.1", "26.1.1", "26.1.2" -> "~1.18.0";
            case "26.2" -> "~1.19.0";
            case "26.3" -> "~1.20.0";
            case "26.4", "26.4.1" -> "~1.21.0";
            default -> throw new AssertionError("No verified Baritone line for " + game);
        };
        var dependency = metadata("stashroute").getAsJsonObject("depends").get("baritone");
        assertNotNull(dependency, "Fabric must refuse to load StashRoute without Baritone");
        assertEquals(expected, dependency.getAsString());
        var actual = Version.parse(metadata("baritone").get("version").getAsString());
        assertTrue(VersionPredicate.parse(expected).test(actual), () -> "Baritone JAR does not match Minecraft " + game);
    }

    @Test void settingsSaveMixinTargetsTheRealSynchronizedMethod() throws Exception {
        var loader = getClass().getClassLoader();
        var settings = Class.forName("baritone.api.Settings", false, loader);
        var util = Class.forName("baritone.api.utils.SettingsUtil", false, loader);
        var save = util.getDeclaredMethod("save", settings);
        assertEquals(void.class, save.getReturnType());
        assertTrue(Modifier.isStatic(save.getModifiers()));
        assertTrue(Modifier.isSynchronized(save.getModifiers()), "Save must hold the same class monitor as WalkingSettings");
    }

    private JsonObject metadata(String id) throws Exception {
        var resources = getClass().getClassLoader().getResources("fabric.mod.json");
        while (resources.hasMoreElements()) {
            var metadata = json(resources.nextElement());
            if (id.equals(metadata.get("id").getAsString())) return metadata;
        }
        throw new AssertionError("Missing " + id + " in the test runtime classpath");
    }

    private static JsonObject json(URL url) throws Exception {
        assertNotNull(url);
        try (var reader = new InputStreamReader(url.openStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
