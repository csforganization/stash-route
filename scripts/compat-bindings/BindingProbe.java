import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.jar.JarFile;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/** Resolve the shipped bridge classes. No Fabric entrypoints, server, client or clicks. */
public class BindingProbe {
    private static JsonObject metadata(String jar) throws Exception {
        try (JarFile zip = new JarFile(jar);
             var in = new InputStreamReader(zip.getInputStream(zip.getJarEntry("fabric.mod.json")), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static Object staticField(String owner, String name) throws ReflectiveOperationException {
        Field field = Class.forName(owner).getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    public static void main(String[] args) throws Exception {
        String game = args[0];
        try (var in = new InputStreamReader(Objects.requireNonNull(BindingProbe.class.getResourceAsStream("/version.json")), StandardCharsets.UTF_8)) {
            check(game.equals(JsonParser.parseReader(in).getAsJsonObject().get("id").getAsString()), "Unexpected Minecraft runtime");
        }
        var mod = metadata("/subject.jar");
        check("stashroute".equals(mod.get("id").getAsString())
                && game.equals(mod.getAsJsonObject("depends").get("minecraft").getAsString()), "Wrong subject JAR");
        for (int i = 2; i < args.length; i++) {
            var optional = metadata(args[i]);
            var rule = optional.getAsJsonObject("depends").get("minecraft");
            if (rule != null) {
                var predicates = rule.isJsonArray() ? rule.getAsJsonArray().asList() : java.util.List.of(rule);
                boolean match = false;
                for (var p : predicates) match |= VersionPredicate.parse(p.getAsString()).test(Version.parse(game));
                check(match, optional.get("id") + " excludes Minecraft " + game);
            }
        }
        var ctor = Class.forName("dev.stashroute.map.XaeroView").getDeclaredConstructor();
        ctor.setAccessible(true);
        ctor.newInstance();
        check(staticField("dev.stashroute.transfer.InventoryProfilesSlots$Api", "BINDING") != null, "Unbound IPN facade");
        boolean send = staticField("dev.stashroute.transfer.QuickOpen$Api", "OPEN") != null;
        boolean expected = switch (args[1]) { case "bound" -> true; case "rejected" -> false; default -> throw new IllegalArgumentException(args[1]); };
        check(send == expected, "Unexpected Quick Shulker binding: " + send);
        System.out.printf("PASS %s: Xaero and IPN bound, Quick Shulker %s (no packet sent)%n", game, args[1]);
    }
}
