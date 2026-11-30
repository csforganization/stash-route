package dev.stashroute.navigation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Searches possible interaction feet, not routes. The caller supplies terrain and outline tests. */
final class InteractionPositions {
    private static final int MAX_SEARCH_RADIUS = 7;
    private static final int MAX_GOALS = 16;
    private static final Comparator<BlockPos> XYZ = Comparator.<BlockPos>comparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ);

    private InteractionPositions() {}

    static List<BlockPos> find(BlockPos first, BlockPos second, Vec3 playerFeet, double eyeHeight, double reach,
                               Set<BlockPos> excluded, Function<BlockPos, Vec3> standingEye,
                               BiPredicate<Vec3, BlockPos> visible) {
        if (!(reach > 0) || !Double.isFinite(reach) || !Double.isFinite(eyeHeight)) return List.of();
        double limit = reach * reach;
        AABB firstBlock = new AABB(first);
        AABB secondBlock = second == null ? null : new AABB(second);
        Set<BlockPos> cells = new HashSet<>();
        collect(first, firstBlock, eyeHeight, reach, limit, cells);
        if (second != null) collect(second, secondBlock, eyeHeight, reach, limit, cells);
        var choices = cells.stream().filter(pos -> !excluded.contains(pos))
                .sorted(Comparator.<BlockPos>comparingDouble(pos -> playerFeet.distanceToSqr(Vec3.atBottomCenterOf(pos)))
                        .thenComparing(XYZ)).toList();
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos pos : choices) {
            Vec3 eye = standingEye.apply(pos);
            if (eye == null) continue;
            if (firstBlock.distanceToSqr(eye) < limit && visible.test(eye, first)
                    || secondBlock != null && secondBlock.distanceToSqr(eye) < limit && visible.test(eye, second)) {
                result.add(pos);
                if (result.size() == MAX_GOALS) break;
            }
        }
        return List.copyOf(result);
    }

    private static void collect(BlockPos target, AABB block, double eyeHeight, double reach, double limit,
                                Set<BlockPos> cells) {
        int radius = (int) Math.ceil(Math.min(reach, MAX_SEARCH_RADIUS));
        int below = (int) Math.floor(eyeHeight);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                for (int y = -radius - below; y <= radius - below + 1; y++) {
                    BlockPos pos = target.offset(x, y, z);
                    Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, eyeHeight, 0);
                    if (block.distanceToSqr(eye) < limit) cells.add(pos);
                }
            }
        }
    }
}
