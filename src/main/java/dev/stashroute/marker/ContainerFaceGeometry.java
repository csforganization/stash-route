package dev.stashroute.marker;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Builds geometry just in front of a face, with all in-plane coordinates safely within its perimeter. */
final class ContainerFaceGeometry {
    private static final double SURFACE_OFFSET = .008;
    private static final double BORDER_INSET = .052;

    record Face(Vec3 origin, Vec3 u, Vec3 v, Vec3 normal, double width, double height) {
        Vec3 at(double x, double y, double depth) {
            return origin.add(u.scale(x)).add(v.scale(y)).add(normal.scale(depth));
        }

        List<Vec3> border() {
            double margin = Math.min(BORDER_INSET, Math.min(width, height) * .15);
            return List.of(at(margin, margin, 0), at(width - margin, margin, 0),
                    at(width - margin, height - margin, 0), at(margin, height - margin, 0));
        }

        Vec3 crystalCenter() {
            // Center horizontal faces while keeping the raised crystal on vertical faces.
            double vFraction = normal.y == 0 ? .67 : .5;
            return at(width * .5, height * vFraction, .003);
        }
    }

    private ContainerFaceGeometry() {}

    static Face face(AABB box, Direction side) {
        double x = box.getXsize(), y = box.getYsize(), z = box.getZsize();
        Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
        Vec3 min = box.getMinPosition().add(normal.scale(SURFACE_OFFSET));
        Vec3 east = new Vec3(1, 0, 0), up = new Vec3(0, 1, 0), south = new Vec3(0, 0, 1);
        return switch (side) {
            case DOWN -> new Face(min, east, south, normal, x, z);
            case UP -> new Face(min.add(0, y, 0), east, south, normal, x, z);
            case NORTH -> new Face(min, east, up, normal, x, y);
            case SOUTH -> new Face(min.add(0, 0, z), east, up, normal, x, y);
            case WEST -> new Face(min, south, up, normal, z, y);
            case EAST -> new Face(min.add(x, 0, 0), south, up, normal, z, y);
        };
    }

    static List<Direction> exposedFaces(AABB box, Vec3 eye) {
        if (box.contains(eye)) return List.of();
        return java.util.Arrays.stream(Direction.values()).filter(side -> facing(box, eye, side)).toList();
    }

    /** True only when a touching neighbor covers the face's safely inset interior in full. */
    static boolean fullyCovered(AABB box, Direction side, AABB neighbor) {
        double epsilon = 1.0e-6;
        boolean touches = switch (side) {
            case DOWN -> Math.abs(neighbor.maxY - box.minY) < epsilon;
            case UP -> Math.abs(neighbor.minY - box.maxY) < epsilon;
            case NORTH -> Math.abs(neighbor.maxZ - box.minZ) < epsilon;
            case SOUTH -> Math.abs(neighbor.minZ - box.maxZ) < epsilon;
            case WEST -> Math.abs(neighbor.maxX - box.minX) < epsilon;
            case EAST -> Math.abs(neighbor.minX - box.maxX) < epsilon;
        };
        if (!touches) return false;
        double inset = Math.min(BORDER_INSET, Math.min(box.getXsize(), Math.min(box.getYsize(), box.getZsize())) * .05);
        return switch (side) {
            case DOWN, UP -> covers(neighbor.minX, neighbor.maxX, box.minX + inset, box.maxX - inset)
                    && covers(neighbor.minZ, neighbor.maxZ, box.minZ + inset, box.maxZ - inset);
            case NORTH, SOUTH -> covers(neighbor.minX, neighbor.maxX, box.minX + inset, box.maxX - inset)
                    && covers(neighbor.minY, neighbor.maxY, box.minY + inset, box.maxY - inset);
            case WEST, EAST -> covers(neighbor.minZ, neighbor.maxZ, box.minZ + inset, box.maxZ - inset)
                    && covers(neighbor.minY, neighbor.maxY, box.minY + inset, box.maxY - inset);
        };
    }

    private static boolean covers(double actualMin, double actualMax, double wantedMin, double wantedMax) {
        return actualMin <= wantedMin && actualMax >= wantedMax;
    }

    static boolean facing(AABB b, Vec3 eye, Direction side) {
        double separation = switch (side) {
            case DOWN -> b.minY - eye.y;
            case UP -> eye.y - b.maxY;
            case NORTH -> b.minZ - eye.z;
            case SOUTH -> eye.z - b.maxZ;
            case WEST -> b.minX - eye.x;
            case EAST -> eye.x - b.maxX;
        };
        return separation > 0;
    }

    static Direction facing(AABB b, Vec3 eye) {
        double best = 0;
        Direction face = null;
        for (Direction side : Direction.values()) {
            double separation = switch (side) {
                case DOWN -> b.minY - eye.y;
                case UP -> eye.y - b.maxY;
                case NORTH -> b.minZ - eye.z;
                case SOUTH -> eye.z - b.maxZ;
                case WEST -> b.minX - eye.x;
                case EAST -> eye.x - b.maxX;
            };
            if (separation > best) {
                best = separation;
                face = side;
            }
        }
        return face;
    }
}
