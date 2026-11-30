package dev.stashroute.marker;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Client extraction policy, independent of the rendering pipeline. */
final class MarkerSelection {
    private static final int RADIUS = 24;
    private static final double RADIUS_SQUARED = RADIUS * RADIUS;

    // StoredContainer is immutable; only a changed snapshot needs to copy and inspect its stacks.
    // Recycle two maps and retain only snapshots used in the last frame, by identity, not record equality.
    private IdentityHashMap<StoredContainer, MarkerStatus> previous = new IdentityHashMap<>();
    private IdentityHashMap<StoredContainer, MarkerStatus> current = new IdentityHashMap<>();

    record Marker(ContainerKey key, Vec3 center, MarkerStatus status, boolean transferTarget, boolean aimed) {}

    static boolean activeLevel(Object extracted, Object live, Object bound, boolean screenOpen) {
        // Identity matters even between levels with the same dimension; the bucket is tied to its level.
        return !screenOpen && live != null && extracted == live && bound == live;
    }

    static ContainerKey aimedKey(HitResult originalHit, Function<BlockPos, Optional<ContainerKey>> resolveLoaded) {
        if (!(originalHit instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || hit.isWorldBorderHit()) return null;
        return resolveLoaded.apply(hit.getBlockPos()).orElse(null);
    }

    List<Marker> selectNearby(WarehouseStore.Bucket bucket, Vec3 player,
                              Function<BlockPos, Optional<ContainerKey>> resolveLoaded,
                              ContainerKey transferTarget, ContainerKey aimed) {
        // A double chest's midpoint is in one of its two indexed chunks, even at the range edge.
        var candidates = bucket.keysInChunksCovering(
                (int) Math.floor(player.x - RADIUS), (int) Math.floor(player.z - RADIUS),
                (int) Math.floor(player.x + RADIUS), (int) Math.floor(player.z + RADIUS));
        return select(candidates, player, resolveLoaded, bucket::entry, transferTarget, aimed);
    }

    List<Marker> select(Iterable<ContainerKey> classified, Vec3 player,
                        Function<BlockPos, Optional<ContainerKey>> resolveLoaded,
                        Function<ContainerKey, StoredContainer> stored,
                        ContainerKey transferTarget, ContainerKey aimed) {
        var markers = new ArrayList<Marker>();
        var seen = new HashSet<ContainerKey>();
        for (ContainerKey key : classified) {
            Vec3 center = Vec3.atCenterOf(key.first());
            if (key.second() != null) center = center.lerp(Vec3.atCenterOf(key.second()), 0.5);
            if (center.distanceToSqr(player) > RADIUS_SQUARED || !seen.add(key)
                    || resolveLoaded.apply(key.first()).filter(key::equals).isEmpty()) continue;
            StoredContainer entry = stored.apply(key);
            if (entry == null) continue;
            MarkerStatus status = current.get(entry);
            if (status == null) {
                status = previous.get(entry);
                if (status == null) status = MarkerStatus.from(entry);
                current.put(entry, status);
            }
            markers.add(new Marker(key, center, status, key.equals(transferTarget), key.equals(aimed)));
        }
        var recycled = previous;
        previous = current;
        current = recycled;
        current.clear();
        return List.copyOf(markers);
    }

    void clear() {
        previous.clear();
        current.clear();
    }
}
