package dev.stashroute.transfer;

import java.util.Comparator;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A reachable face for placing into air, with room to open the lid and recover the drop. */
record PlacementSite(BlockPos pos, BlockState floor, Direction face, BlockState support, boolean sneak, int feetY) {
    static PlacementSite find(ClientLevel level, LocalPlayer player) {
        var feet = feet(player);
        var nearby = BlockPos.betweenClosedStream(feet.offset(-1, 0, -1), feet.offset(1, 0, 1))
                .filter(p -> !p.equals(feet)).map(BlockPos::immutable)
                .sorted(Comparator.comparingDouble(p -> player.position().distanceToSqr(Vec3.atBottomCenterOf(p))))
                .toList();
        // An ordinary floor always wins. Only try secondary use on visible, safe surfaces
        // when no normal placement is possible, including the top of an adjacent chest.
        for (var pos : nearby) {
            if (!level.isLoaded(pos)) continue;
            var floor = level.getBlockState(pos.below());
            if (floor.hasBlockEntity() || floor.isSignalSource() || floor.is(Blocks.NOTE_BLOCK)
                    || floor.getMenuProvider(level, pos.below()) != null) continue;
            var site = new PlacementSite(pos, floor, Direction.UP, floor, false, feet.getY());
            if (site.support(level, player) != null) return site;
        }
        for (int height = 0; height <= 1; height++) {
            for (var cell : nearby) {
                var pos = cell.above(height);
                if (!level.isLoaded(pos) || !level.getBlockState(pos).isAir()) continue;
                var floor = level.getBlockState(pos.below());
                var top = new PlacementSite(pos, floor, Direction.UP, floor, true, feet.getY());
                if (top.support(level, player) != null) return top;
                for (var face : Direction.Plane.HORIZONTAL) {
                    var anchor = pos.relative(face.getOpposite());
                    if (!level.isLoaded(anchor)) continue;
                    var side = new PlacementSite(pos, floor, face, level.getBlockState(anchor), true, feet.getY());
                    if (side.support(level, player) != null) return side;
                }
            }
        }
        return null;
    }

    BlockPos anchor() { return pos.relative(face.getOpposite()); }

    BlockHitResult support(ClientLevel level, LocalPlayer player) {
        var anchor = anchor();
        var bounds = new AABB(pos).expandTowards(face.getStepX() * .5, face.getStepY() * .5, face.getStepZ() * .5);
        if (!clear(level) || !player.onGround() || !level.isLoaded(anchor) || !level.mayInteract(player, anchor)
                || !level.mayInteract(player, pos) || !player.isWithinBlockInteractionRange(anchor, 0)
                || level.getBlockState(anchor) != support || !surface(level, anchor, support)
                || !level.getEntities(player, bounds).isEmpty() || bounds.intersects(player.getBoundingBox())
                || !safeToCollect(level, player)) return null;
        var shape = support.getShape(level, anchor);
        if (shape.isEmpty()) return null;
        var box = shape.bounds().move(anchor);
        var end = box.getCenter().relative(face, face.getAxis().choose(box.getXsize(), box.getYsize(), box.getZsize()) / 2 - .01);
        var hit = clip(level, player, end);
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(anchor)
                && !hit.isInside() && !hit.isWorldBorderHit() && hit.getDirection() == face ? hit : null;
    }

    boolean clear(ClientLevel level) {
        return level.isLoaded(pos) && level.isInWorldBounds(pos.above()) && level.getWorldBorder().isWithinBounds(pos)
                && level.getBlockState(pos).isAir() && lidClear(level) && safeFloor(level);
    }

    private boolean lidClear(ClientLevel level) {
        return level.getBlockState(pos.above()).isAir() && level.getBlockState(pos.relative(face)).isAir();
    }

    private boolean safeFloor(ClientLevel level) {
        var below = pos.below();
        return level.getBlockState(below) == floor && surface(level, below, floor);
    }

    private static boolean surface(ClientLevel level, BlockPos pos, BlockState state) {
        if (hazard(state)) return false;
        if (state.is(Blocks.CHEST) || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.ENDER_CHEST)) return true;
        return state.isCollisionShapeFullBlock(level, pos) && state.isFaceSturdy(level, pos, Direction.UP)
                && (!state.hasBlockEntity() || state.getMenuProvider(level, pos) != null)
                && !(state.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock);
    }

    private static boolean hazard(BlockState state) {
        return !state.getFluidState().isEmpty() || state.is(BlockTags.FIRE) || state.is(Blocks.CACTUS)
                || state.is(Blocks.HOPPER) || state.is(Blocks.NETHER_PORTAL) || state.is(Blocks.END_PORTAL)
                || state.is(Blocks.PISTON_HEAD) || state.is(Blocks.MOVING_PISTON) || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
    }

    boolean safeToCollect(ClientLevel level, LocalPlayer player) {
        if (!safeFloor(level) || !lidClear(level) || !safeEdges(level)) return false;
        return level.getEntities(player, nearby(), entity -> entity instanceof ItemEntity || competitor(entity)).isEmpty();
    }

    // A survival drop may bounce one cell sideways. For a site on a chest, the original
    // floor one level lower is also safe. Never plan to follow a drop down a ledge.
    private boolean safeEdges(ClientLevel level) {
        for (var neighbor : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
            if (neighbor.equals(pos)) continue;
            if (!level.isLoaded(neighbor)) return false;
            for (BlockPos p = neighbor; ; p = p.below()) {
                var state = level.getBlockState(p);
                if (hazard(state)) return false;
                if (state.isFaceSturdy(level, p, Direction.UP) || state.is(Blocks.CHEST)
                        || state.is(Blocks.TRAPPED_CHEST) || state.is(Blocks.ENDER_CHEST)) break;
                if (p.getY() < feetY) return false;
            }
        }
        return true;
    }

    private static boolean competitor(net.minecraft.world.entity.Entity entity) {
        return entity instanceof net.minecraft.world.entity.player.Player
                || entity instanceof net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
    }

    AABB nearby() { return new AABB(pos).inflate(1.75, 1, 1.75); }

    // A chest stands 7/8 of a block high. Match Baritone's feet cell on these tops.
    static BlockPos feet(LocalPlayer player) {
        return BlockPos.containing(player.position().add(0, .1251, 0));
    }

    /** Only step onto a raised support after our block has gone and both cells are clear. */
    BlockPos pickupStep(ClientLevel level, LocalPlayer player, ItemEntity item) {
        var feet = feet(player);
        if (!clear(level) || !safeEdges(level) || !player.onGround()
                || !level.getEntities(player, nearby(), e -> competitor(e) || e instanceof ItemEntity && e != item).isEmpty()) return null;
        var drop = item.position();
        if (pos.getY() == feetY + 1 && feet.getY() == feetY && pos.below().distManhattan(feet) == 1
                && level.getBlockState(feet.above(2)).isAir() && drop.y >= feetY + .75
                && level.getEntities(player, new AABB(pos).expandTowards(0, 1, 0), e -> e != item).isEmpty()
                && Vec3.atBottomCenterOf(pos).distanceToSqr(drop) < player.position().distanceToSqr(drop)) {
            return pos;
        }
        if (feet.getY() != feetY) return null;
        return BlockPos.betweenClosedStream(feet.offset(-1, 0, -1), feet.offset(1, 0, 1))
                .filter(p -> !p.equals(feet) && p.closerThan(new BlockPos(pos.getX(), feetY, pos.getZ()), 1.5))
                .map(BlockPos::immutable)
                .filter(p -> Vec3.atBottomCenterOf(p).distanceToSqr(drop) < Vec3.atBottomCenterOf(feet).distanceToSqr(drop))
                .filter(p -> walkable(level, p) && (p.getX() == feet.getX() || p.getZ() == feet.getZ()
                        || walkable(level, new BlockPos(feet.getX(), feet.getY(), p.getZ()))
                        && walkable(level, new BlockPos(p.getX(), feet.getY(), feet.getZ()))))
                .min(Comparator.comparingDouble(p -> Vec3.atBottomCenterOf(p).distanceToSqr(drop))).orElse(null);
    }

    private static boolean walkable(ClientLevel level, BlockPos p) {
        var below = p.below();
        return level.isLoaded(p) && level.getWorldBorder().isWithinBounds(p)
                && level.getBlockState(p).isAir() && level.getBlockState(p.above()).isAir()
                && surface(level, below, level.getBlockState(below))
                && level.getBlockState(below).isCollisionShapeFullBlock(level, below);
    }

    BlockHitResult hit(ClientLevel level, LocalPlayer player) {
        if (!level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !player.isWithinBlockInteractionRange(pos, 0)) return null;
        var boxes = level.getBlockState(pos).getShape(level, pos).toAabbs().stream().map(b -> b.move(pos)).toList();
        return ContainerReach.find(player.getEyePosition(), pos, boxes, player.blockInteractionRange(),
                end -> clip(level, player, end));
    }

    private static BlockHitResult clip(ClientLevel level, LocalPlayer player, Vec3 end) {
        return level.clip(new ClipContext(player.getEyePosition(), end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }
}
