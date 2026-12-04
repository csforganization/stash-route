package dev.stashroute.storage;

import java.util.Comparator;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/** One physical container with one or two block positions in canonical order. */
public record ContainerKey(BlockPos first, BlockPos second, Identifier blockId) {
    private static final Comparator<BlockPos> ORDER = Comparator.<BlockPos>comparingInt(BlockPos::getX)
            .thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ);

    public ContainerKey {
        first = Objects.requireNonNull(first, "first").immutable();
        blockId = Objects.requireNonNull(blockId, "blockId");
        if (second != null) {
            second = second.immutable();
            int comparison = ORDER.compare(first, second);
            if (comparison == 0) {
                throw new IllegalArgumentException("A double container needs two different positions");
            }
            if (comparison > 0) {
                BlockPos tmp = first;
                first = second;
                second = tmp;
            }
        }
    }

    boolean containsPosition(BlockPos position) {
        return first.equals(position) || position.equals(second);
    }
}
