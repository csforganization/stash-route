package dev.stashroute.navigation;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.transfer.ContainerReach;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Validates a prospective standing pose against known client terrain and real container outlines. */
final class LoadedInteractionPositions {
    private LoadedInteractionPositions() {}

    static List<BlockPos> find(ClientLevel level, LocalPlayer player, ContainerKey target, Set<BlockPos> excluded) {
        EntityDimensions dimensions = player.getDimensions(Pose.STANDING);
        double reach = player.blockInteractionRange();
        return InteractionPositions.find(target.first(), target.second(), player.position(), dimensions.eyeHeight(), reach,
                excluded, feet -> standingEye(level, dimensions, feet),
                (eye, pos) -> visible(level, player, eye, pos, reach));
    }

    private static Vec3 standingEye(ClientLevel level, EntityDimensions dimensions, BlockPos feet) {
        Vec3 base = Vec3.atBottomCenterOf(feet);
        AABB body = dimensions.makeBoundingBox(base);
        // Vanilla block collision may inspect neighboring shape blocks (e.g. a piston or fence).
        if (!loaded(level, Mth.floor(body.minX) - 1, Mth.floor(body.maxX) + 1,
                Mth.floor(body.minZ) - 1, Mth.floor(body.maxZ) + 1)
                || level.isOutsideBuildHeight(feet.below()) || level.isOutsideBuildHeight(feet.above(2))) return null;

        // Match GoalBlock's integral feet coordinate. Don't infer Baritone's fractional-height/slab indexing.
        BlockPos support = feet.below();
        boolean supported = level.getBlockState(support).getCollisionShape(level, support).toAabbs().stream()
                .anyMatch(box -> box.maxY == 1 && box.minX < .5 && box.maxX > .5 && box.minZ < .5 && box.maxZ > .5);
        if (!supported || !level.getWorldBorder().isWithinBounds(body)
                || level.getBlockCollisions(null, body).iterator().hasNext()
                || !level.getFluidState(support).isEmpty()) return null;
        // Do not plan a standing interaction in water or lava.
        for (int y = Mth.floor(body.minY); y <= Mth.floor(body.maxY); y++) {
            if (!level.getFluidState(new BlockPos(feet.getX(), y, feet.getZ())).isEmpty()) return null;
        }
        return base.add(0, dimensions.eyeHeight(), 0);
    }

    private static boolean visible(ClientLevel level, LocalPlayer player, Vec3 eye, BlockPos pos, double reach) {
        // Keep the entire potential ray and the outline's neighbors in known chunks; client air is not proof.
        if (!level.getWorldBorder().isWithinBounds(pos)
                || !loaded(level, Math.min(Mth.floor(eye.x), pos.getX()) - 1, Math.max(Mth.floor(eye.x), pos.getX()) + 1,
                        Math.min(Mth.floor(eye.z), pos.getZ()) - 1, Math.max(Mth.floor(eye.z), pos.getZ()) + 1)) return false;
        var boxes = level.getBlockState(pos).getShape(level, pos).toAabbs().stream().map(box -> box.move(pos)).toList();
        return ContainerReach.find(eye, pos, boxes, reach, end ->
                level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))) != null;
    }

    private static boolean loaded(ClientLevel level, int minX, int maxX, int minZ, int maxZ) {
        for (int x = minX >> 4; x <= maxX >> 4; x++) {
            for (int z = minZ >> 4; z <= maxZ >> 4; z++) {
                if (!level.getChunkSource().hasChunk(x, z)) return false;
            }
        }
        return true;
    }
}
