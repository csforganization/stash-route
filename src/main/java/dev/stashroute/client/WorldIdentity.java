package dev.stashroute.client;

import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Persistent scope names; a display name never identifies a world or a server. */
final class WorldIdentity {
    private WorldIdentity() {}

    static String server(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String address = raw.strip();
        if (!ServerAddress.isValidAddress(address)) return null;
        ServerAddress parsed = ServerAddress.parseString(address);
        String host = parsed.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) return null;
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
        return "server:" + host + ":" + parsed.getPort();
    }

    static String local(Path worldPath) {
        return "save:" + worldPath.toAbsolutePath().normalize();
    }
}
