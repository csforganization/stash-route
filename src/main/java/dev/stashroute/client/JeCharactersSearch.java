package dev.stashroute.client;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.fabricmc.loader.api.FabricLoader;

/** Optional bridge to JECharacters' own matcher and configuration; no PinIn is bundled. */
final class JeCharactersSearch {
    private static final System.Logger LOGGER = System.getLogger("StashRoute/search");

    // Resolved lazily on the client thread, after the mod entrypoints have run.
    private static final class Installed {
        static Method matcher = resolve();
    }

    private JeCharactersSearch() {}

    static boolean contains(String name, String term) {
        Method matcher = Installed.matcher;
        if (matcher == null || name.isEmpty()) return false;
        try {
            return (boolean) matcher.invoke(null, name, term);
        } catch (ReflectiveOperationException | LinkageError failure) {
            Throwable cause = failure instanceof InvocationTargetException invocation
                    ? invocation.getCause() : failure;
            if (cause instanceof Error fatal && !(fatal instanceof LinkageError)) throw fatal;
            Installed.matcher = null;
            warn(failure);
            return false;
        }
    }

    private static Method resolve() {
        if (!FabricLoader.getInstance().isModLoaded("jecharacters")) return null;
        try {
            // This is a public helper in JECharacters 4.6.9, not a stable API contract.
            Class<?> match = Class.forName("me.towdium.jecharacters.utils.Match", false,
                    JeCharactersSearch.class.getClassLoader());
            Method method = match.getMethod("contains", String.class, CharSequence.class);
            if (method.getReturnType() != boolean.class || !Modifier.isStatic(method.getModifiers())) {
                throw new NoSuchMethodException("Expected static boolean Match.contains(String, CharSequence)");
            }
            return method;
        } catch (ReflectiveOperationException | LinkageError failure) {
            warn(failure);
            return null;
        }
    }

    private static void warn(Throwable failure) {
        LOGGER.log(System.Logger.Level.WARNING,
                "JECharacters matcher unavailable; using ordinary name and ID search", failure);
    }
}
