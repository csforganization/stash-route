import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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

    private static Class<?> shippedClass(String owner) throws Exception {
        Class<?> type = Class.forName(owner, false, BindingProbe.class.getClassLoader());
        var source = type.getProtectionDomain().getCodeSource();
        check(source != null && Path.of(source.getLocation().toURI()).equals(Path.of("/subject.jar")),
                owner + " was not loaded from the supplied installation jar");
        return type;
    }

    private static Object staticField(String owner, String name) throws Exception {
        Field field = shippedClass(owner).getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void checkMinecraft(JsonObject mod, String game, boolean required) throws Exception {
        var rule = mod.getAsJsonObject("depends").get("minecraft");
        if (rule == null) {
            check(!required, "No Minecraft declaration on subject");
            return;
        }
        var predicates = rule.isJsonArray() ? rule.getAsJsonArray().asList() : java.util.List.of(rule);
        var runtime = Version.parse(game);
        for (var p : predicates) if (VersionPredicate.parse(p.getAsString()).test(runtime)) return;
        throw new AssertionError(mod.get("id") + " excludes Minecraft " + game);
    }

    public static void main(String[] args) throws Exception {
        String game = args[0];
        try (var in = new InputStreamReader(Objects.requireNonNull(BindingProbe.class.getResourceAsStream("/version.json")), StandardCharsets.UTF_8)) {
            check(game.equals(JsonParser.parseReader(in).getAsJsonObject().get("id").getAsString()), "Unexpected Minecraft runtime");
        }
        var mod = metadata("/subject.jar");
        check("stashroute".equals(mod.get("id").getAsString()), "Wrong subject JAR");
        checkMinecraft(mod, game, true);
        for (int i = 2; i < args.length; i++) checkMinecraft(metadata(args[i]), game, false);
        var ctor = shippedClass("dev.stashroute.map.XaeroView").getDeclaredConstructor();
        ctor.setAccessible(true);
        ctor.newInstance();
        check(staticField("dev.stashroute.transfer.InventoryProfilesSlots$Api", "BINDING") != null, "Unbound IPN facade");
        boolean send = staticField("dev.stashroute.transfer.QuickOpen$Api", "OPEN") != null;
        boolean expected = switch (args[1]) {
            case "bound" -> true;
            case "absent", "rejected" -> false;
            default -> throw new IllegalArgumentException(args[1]);
        };
        check(send == expected, "Unexpected Quick Shulker binding: " + send);
        System.out.printf("PASS %s: Xaero and IPN bound, Quick Shulker %s (no packet sent)%n", game, args[1]);
    }
}
