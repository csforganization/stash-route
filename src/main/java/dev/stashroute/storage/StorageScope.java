package dev.stashroute.storage;

import java.util.Objects;
import net.minecraft.resources.Identifier;

/** The world identity is supplied by the caller (server address or local save identity). */
public record StorageScope(String world, Identifier dimension) {
    public StorageScope {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(dimension, "dimension");
        if (world.isBlank()) {
            throw new IllegalArgumentException("World identity is blank");
        }
    }
}
