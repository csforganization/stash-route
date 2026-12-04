package dev.stashroute.marker;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.ContainerResolver;
import dev.stashroute.storage.WarehouseStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Depth-tested, client-only outlines on the bodies of nearby classified containers. */
public final class ClassifiedMarkers {
    private static final RenderStateDataKey<List<Outline>> OUTLINES =
            RenderStateDataKey.create(() -> "stashroute:container_outlines");
    private static final RenderStateDataKey<AABB> AREA = RenderStateDataKey.create(() -> "stashroute:batch_area");
    private static final int TARGET = 0xffffd45c;
    private static final int BATCH = 0xffc6a6ff;
    private record Outline(AABB bounds, int color, boolean emphasized,
                           List<Direction> faces) {}

    private ClassifiedMarkers() {}

    /** Suppliers expose the current bucket, its bound level and the active transfer target, or null. */
    public static void register(Supplier<WarehouseStore.Bucket> bucket, Supplier<ClientLevel> boundLevel,
                                Supplier<ContainerKey> transferTarget, Supplier<Set<ContainerKey>> batchSelection,
                                Supplier<AABB> batchArea) {
        var selection = new MarkerSelection();
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            var client = Minecraft.getInstance();
            var level = context.level();
            var player = client.player;
            var connection = client.getConnection();
            var outlines = new ArrayList<Outline>();
            AABB area = null;
            if (player != null && player.level() == level && connection != null && connection.getLevel() == level
                    && !client.gui.hud.isHidden()
                    && MarkerSelection.activeLevel(level, client.level, boundLevel.get(), client.gui.screen() != null)) {
                area = batchArea.get();
                var current = bucket.get();
                if (current != null) {
                    var hit = client.hitResult;
                    ContainerKey aimed = null;
                    if (client.getCameraEntity() == player && client.options.getCameraType().isFirstPerson()
                            && hit instanceof BlockHitResult block
                            && player.isWithinBlockInteractionRange(block.getBlockPos(), 0)) {
                        aimed = MarkerSelection.aimedKey(hit, pos -> ContainerResolver.resolve(level, pos));
                    }
                    var selected = batchSelection.get();
                    for (var key : selected) {
                        if (Vec3.atCenterOf(key.first()).distanceToSqr(player.position()) <= 24 * 24
                                && ContainerResolver.resolve(level, key.first()).filter(key::equals).isPresent()) {
                            outlines.add(outline(level, key, BATCH, true));
                        }
                    }
                    for (var marker : selection.selectNearby(current, player.position(),
                            pos -> ContainerResolver.resolve(level, pos), transferTarget.get(), aimed)) {
                        var key = marker.key();
                        if (!selected.contains(key)) {
                            outlines.add(outline(level, key,
                                    marker.transferTarget() ? TARGET : marker.status().color(),
                                    marker.aimed() || marker.transferTarget()));
                        }
                    }
                }
            }
            if (outlines.isEmpty()) selection.clear();
            context.levelState().setData(OUTLINES, List.copyOf(outlines));
            context.levelState().setData(AREA, area);
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            var state = context.levelState();
            var outlines = state.getData(OUTLINES);
            var area = state.getData(AREA);
            if (area == null && (outlines == null || outlines.isEmpty())) return;
            Vec3 eye = state.cameraRenderState.pos;
            // Translucent lines retain the scene's depth test: walls continue to occlude markers.
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.linesTranslucent(),
                    (pose, vertices) -> {
                        if (area != null) drawArea(pose, vertices, area.inflate(.018), eye);
                        if (outlines != null) for (var outline : outlines) draw(pose, vertices, outline, eye);
                    });
            if (outlines == null || outlines.isEmpty()) return;
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.debugQuads(),
                    (pose, vertices) -> {
                        for (var outline : outlines) drawGem(pose, vertices, outline, eye);
                    });
        });
    }

    private static Outline outline(ClientLevel level, ContainerKey key, int color, boolean emphasized) {
        var first = bounds(level, key.first());
        var bounds = key.second() == null ? first : first.minmax(bounds(level, key.second()));
        var faces = new ArrayList<Direction>(List.of(Direction.values()));
        faces.removeIf(side -> coveredByLoadedNeighbor(level, bounds, key, side));
        return new Outline(bounds, color, emphasized, List.copyOf(faces));
    }

    private static boolean coveredByLoadedNeighbor(ClientLevel level, AABB bounds, ContainerKey key, Direction side) {
        BlockPos source = switch (side.getAxis()) {
            case X -> key.second() == null ? key.first()
                    : side == Direction.WEST
                            ? (key.first().getX() < key.second().getX() ? key.first() : key.second())
                            : (key.first().getX() > key.second().getX() ? key.first() : key.second());
            case Z -> key.second() == null ? key.first()
                    : side == Direction.NORTH
                            ? (key.first().getZ() < key.second().getZ() ? key.first() : key.second())
                            : (key.first().getZ() > key.second().getZ() ? key.first() : key.second());
            case Y -> side == Direction.UP && key.second() != null && key.second().getY() > key.first().getY()
                    ? key.second() : key.first();
        };
        BlockPos neighborPos = source.relative(side);
        if (!level.hasChunkAt(neighborPos) || neighborPos.equals(key.first()) || neighborPos.equals(key.second())) return false;
        var neighborState = level.getBlockState(neighborPos);
        if (neighborState.isAir()) return false;
        var shape = neighborState.getShape(level, neighborPos);
        return !shape.isEmpty() && ContainerFaceGeometry.fullyCovered(bounds, side, shape.bounds().move(neighborPos));
    }

    private static AABB bounds(ClientLevel level, BlockPos pos) {
        var shape = level.getBlockState(pos).getShape(level, pos);
        return shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos);
    }

    private static void drawArea(PoseStack.Pose pose, VertexConsumer vertices, AABB area, Vec3 eye) {
        Vec3[] corners = new Vec3[8];
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vec3((i & 1) == 0 ? area.minX : area.maxX,
                    (i & 2) == 0 ? area.minY : area.maxY, (i & 4) == 0 ? area.minZ : area.maxZ).subtract(eye);
        }
        for (int i = 0; i < corners.length; i++) {
            for (int axis = 1; axis <= 4; axis <<= 1) {
                if ((i & axis) == 0) line(pose, vertices, corners[i], corners[i | axis], BATCH, 2f);
            }
        }
    }

    private static void draw(PoseStack.Pose pose, VertexConsumer vertices, Outline outline, Vec3 eye) {
        for (Direction side : ContainerFaceGeometry.exposedFaces(outline.bounds(), eye)) {
            if (!outline.faces().contains(side)) continue;
            var face = ContainerFaceGeometry.face(outline.bounds(), side);
            var corners = face.border();
            for (int i = 0; i < corners.size(); i++) {
                glow(pose, vertices, corners.get(i).subtract(eye), corners.get((i + 1) % corners.size()).subtract(eye),
                        outline.color(), outline.emphasized());
            }
            Vec3[] ring = gemRing(face, eye);
            for (int i = 0; i < ring.length; i++) {
                line(pose, vertices, ring[i], ring[(i + 1) % ring.length], 0xffdff7ff, 1.4f);
            }
        }
    }

    private static Vec3[] gemRing(ContainerFaceGeometry.Face face, Vec3 eye) {
        Vec3 center = face.crystalCenter().subtract(eye);
        double r = Math.min(face.width(), face.height()) * .127;
        return new Vec3[] {center.add(face.v().scale(r * 1.2)), center.add(face.u().scale(r)),
                center.subtract(face.v().scale(r * 1.2)), center.subtract(face.u().scale(r))};
    }

    private static void drawGem(PoseStack.Pose pose, VertexConsumer vertices, Outline outline, Vec3 eye) {
        for (Direction side : ContainerFaceGeometry.exposedFaces(outline.bounds(), eye)) {
            if (!outline.faces().contains(side)) continue;
            var face = ContainerFaceGeometry.face(outline.bounds(), side);
            Vec3 center = face.crystalCenter().subtract(eye);
            Vec3[] ring = gemRing(face, eye);
            int[] mixes = {82, 166, 224, 120};
            for (int i = 0; i < ring.length; i++) {
                Vec3 corner = ring[i];
                Vec3 next = ring[(i + 1) % ring.length];
                Vec3 previous = ring[(i + ring.length - 1) % ring.length];
                int tone = gemTone(outline.color(), mixes[i]);
                coloredVertex(pose, vertices, corner, tone);
                coloredVertex(pose, vertices, corner.lerp(next, .5), tone);
                coloredVertex(pose, vertices, center, gemTone(outline.color(), 224));
                coloredVertex(pose, vertices, corner.lerp(previous, .5), tone);
            }
        }
    }

    private static int gemTone(int color, int tint) {
        int r = mix((color >>> 16) & 255, 242, tint);
        int g = mix((color >>> 8) & 255, 255, tint);
        int b = mix(color & 255, 255, tint);
        return 0xee000000 | (r << 16) | (g << 8) | b;
    }

    private static int mix(int a, int b, int amount) { return a + (b - a) * amount / 255; }

    private static void glow(PoseStack.Pose pose, VertexConsumer vertices, Vec3 a, Vec3 b, int color, boolean focus) {
        int rgb = color & 0x00ffffff;
        line(pose, vertices, a, b, rgb | (focus ? 0x1f000000 : 0x12000000), focus ? 8f : 5.5f);
        line(pose, vertices, a, b, rgb | (focus ? 0x57000000 : 0x36000000), focus ? 4.8f : 3.2f);
        line(pose, vertices, a, b, color, focus ? 2.3f : 1.45f);
    }

    private static void line(PoseStack.Pose pose, VertexConsumer vertices, Vec3 a, Vec3 b, int color, float width) {
        Vec3 direction = b.subtract(a).normalize();
        vertex(pose, vertices, a, direction, color, width);
        vertex(pose, vertices, b, direction, color, width);
    }

    private static void coloredVertex(PoseStack.Pose pose, VertexConsumer vertices, Vec3 pos, int color) {
        vertices.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z).setColor(color);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vertices, Vec3 pos, Vec3 direction, int color, float width) {
        vertices.addVertex(pose, (float) pos.x, (float) pos.y, (float) pos.z).setColor(color)
                .setNormal(pose, (float) direction.x, (float) direction.y, (float) direction.z)
                .setLineWidth(width);
    }
}
