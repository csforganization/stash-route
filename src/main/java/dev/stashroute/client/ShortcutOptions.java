package dev.stashroute.client;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Saves through vanilla and verifies the selected binding on disk. */
final class ShortcutOptions {
    private ShortcutOptions() {}

    static boolean save(Minecraft client, KeyMapping mapping) {
        try {
            client.options.save();
            String prefix = "key_" + mapping.getName() + ":";
            String expected = prefix + mapping.saveString();
            try (var lines = Files.lines(client.gameDirectory.toPath().resolve("options.txt"))) {
                // Vanilla uses the last value if an option appears more than once.
                return lines.filter(line -> line.startsWith(prefix)).reduce((earlier, later) -> later)
                        .filter(expected::equals).isPresent();
            }
        } catch (IOException | UncheckedIOException | SecurityException failure) {
            return false;
        }
    }
}
