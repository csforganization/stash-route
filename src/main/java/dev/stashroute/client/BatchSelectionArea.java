package dev.stashroute.client;

import dev.stashroute.storage.ContainerKey;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;

/** A client-only cuboid. Starting a third corner always replaces the previous selection. */
final class BatchSelectionArea {
    static final int MAX_CHUNK_COLUMNS = 4096;
    private BlockPos first, second;

    BlockPos first() { return first; }
    BlockPos second() { return second; }

    void place(BlockPos pos) {
        if (first == null || second != null) {
            first = pos.immutable();
            second = null;
        } else {
            second = pos.immutable();
        }
    }

    AABB outline() {
        if (first == null) return null;
        AABB start = new AABB(first);
        return second == null ? start : start.minmax(new AABB(second));
    }

    @FunctionalInterface
    interface LoadedPositions {
        /** Null means the chunk is not loaded. An empty iterable means loaded, with no block entities. */
        Iterable<BlockPos> inChunk(int x, int z);
    }

    record Scan(Set<ContainerKey> keys, int unloadedChunks, boolean tooLarge) {}

    Scan scan(LoadedPositions loaded, Function<BlockPos, ContainerKey> resolve) {
        if (second == null) return new Scan(Set.of(), 0, false);
        int minX = Math.min(first.getX(), second.getX()), maxX = Math.max(first.getX(), second.getX());
        int minY = Math.min(first.getY(), second.getY()), maxY = Math.max(first.getY(), second.getY());
        int minZ = Math.min(first.getZ(), second.getZ()), maxZ = Math.max(first.getZ(), second.getZ());
        int minChunkX = minX >> 4, maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4, maxChunkZ = maxZ >> 4;
        long columns = (1L + maxChunkX - minChunkX) * (1L + maxChunkZ - minChunkZ);
        if (columns > MAX_CHUNK_COLUMNS) return new Scan(Set.of(), 0, true);

        var keys = new LinkedHashSet<ContainerKey>();
        int unloaded = 0;
        for (int x = minChunkX; x <= maxChunkX; x++) {
            for (int z = minChunkZ; z <= maxChunkZ; z++) {
                var positions = loaded.inChunk(x, z);
                if (positions == null) {
                    unloaded++;
                    continue;
                }
                for (BlockPos pos : positions) {
                    if (pos.getX() < minX || pos.getX() > maxX || pos.getY() < minY || pos.getY() > maxY
                            || pos.getZ() < minZ || pos.getZ() > maxZ) continue;
                    ContainerKey key = resolve.apply(pos);
                    if (key != null) keys.add(key);
                }
            }
        }
        return new Scan(Set.copyOf(keys), unloaded, false);
    }
}
