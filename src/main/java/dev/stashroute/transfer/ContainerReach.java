package dev.stashroute.transfer;

import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Find an in-range, unobstructed first hit on the target's outline, not on its block center. */
public final class ContainerReach {
    private static final double[] SAMPLES = {.08, .5, .92};

    private ContainerReach() {}

    public static BlockHitResult find(Vec3 eye, BlockPos target, List<AABB> boxes, double reach,
                               Function<Vec3, BlockHitResult> clip) {
        if (!(reach > 0) || !Double.isFinite(reach)) return null;
        double limit = reach * reach;
        for (var box : boxes) {
            if (box.distanceToSqr(eye) >= limit) continue;
            var center = box.getCenter();
            var hit = hit(eye, target, limit, clip, center);
            if (hit != null) return hit;
            var near = new Vec3(interior(eye.x, box.minX, box.maxX), interior(eye.y, box.minY, box.maxY),
                    interior(eye.z, box.minZ, box.maxZ));
            if (!near.equals(center)) {
                hit = hit(eye, target, limit, clip, near);
                if (hit != null) return hit;
            }
            // A center ray can be occluded even when an edge of the same container is visible.
            for (double x : SAMPLES) for (double y : SAMPLES) for (double z : SAMPLES) {
                if (x == .5 && y == .5 && z == .5) continue;
                var point = new Vec3(box.minX + box.getXsize() * x, box.minY + box.getYsize() * y,
                        box.minZ + box.getZsize() * z);
                hit = hit(eye, target, limit, clip, point);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    private static double interior(double value, double min, double max) {
        double margin = Math.min(.01, (max - min) / 4);
        return Math.clamp(value, min + margin, max - margin);
    }

    private static BlockHitResult hit(Vec3 eye, BlockPos target, double limit, Function<Vec3, BlockHitResult> clip,
                                      Vec3 point) {
        var hit = clip.apply(point);
        return hit.getType() == HitResult.Type.BLOCK && !hit.isInside() && !hit.isWorldBorderHit()
                && target.equals(hit.getBlockPos()) && eye.distanceToSqr(hit.getLocation()) < limit ? hit : null;
    }
}
