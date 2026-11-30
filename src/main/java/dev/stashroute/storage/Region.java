package dev.stashroute.storage;

import java.util.Objects;
import net.minecraft.core.BlockPos;

/** Inclusive X/Z rectangle, independent of build height. */
public record Region(String id, String name, int minX, int minZ, int maxX, int maxZ) {
    public Region {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (minX > maxX) {
            int previous = minX;
            minX = maxX;
            maxX = previous;
        }
        if (minZ > maxZ) {
            int previous = minZ;
            minZ = maxZ;
            maxZ = previous;
        }
    }

    public boolean contains(BlockPos pos) {
        return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    public boolean contains(ContainerKey key) {
        return contains(key.first()) || (key.second() != null && contains(key.second()));
    }
}
