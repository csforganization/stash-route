package dev.stashroute.storage;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Resolves supported storage from loaded client block states. */
public final class ContainerResolver {
    private static final Identifier BARREL = Identifier.withDefaultNamespace("barrel");

    private ContainerResolver() {}

    public static Optional<ContainerKey> resolve(ClientLevel level, BlockPos pos) {
        return resolveLoadedState(p -> loadedState(level, p), pos, CarpetLargeBarrel.enabled(level),
                key -> CarpetLargeBarrel.acceptsPair(level, key));
    }

    static Optional<ContainerKey> resolve(ClientLevel level, BlockPos pos, Predicate<ContainerKey> barrelPair) {
        return resolveLoadedState(p -> loadedState(level, p), pos, true, barrelPair);
    }

    /** Loaded is an availability filter, not evidence that an unloaded block was removed. */
    public static boolean isLoaded(ClientLevel level, ContainerKey key) {
        return hasChunk(level, key.first()) || (key.second() != null && hasChunk(level, key.second()));
    }

    public static boolean allChunksLoaded(ClientLevel level, ContainerKey key) {
        return hasChunk(level, key.first()) && (key.second() == null || hasChunk(level, key.second()));
    }

    static Optional<ContainerKey> resolveLoadedState(Function<BlockPos, BlockState> states, BlockPos pos) {
        return resolveLoadedState(states, pos, false);
    }

    static Optional<ContainerKey> resolveLoadedState(Function<BlockPos, BlockState> states, BlockPos pos, boolean largeBarrel) {
        return resolveLoadedState(states, pos, largeBarrel, key -> true);
    }

    static Optional<ContainerKey> resolveLoadedState(Function<BlockPos, BlockState> states, BlockPos pos, boolean largeBarrel,
                                                     Predicate<ContainerKey> barrelPair) {
        BlockState state = states.apply(pos);
        Identifier id = supportedId(state);
        if (id == null) return Optional.empty();
        BlockPos other = partner(pos, state, largeBarrel);
        if (other != null) {
            BlockState adjacent = states.apply(other);
            if (adjacent == null) return Optional.empty();
            if (!reciprocal(pos, state, other, adjacent)) {
                if (!BARREL.equals(id)) return Optional.empty();
                other = null;
            }
        }
        var key = new ContainerKey(pos, other, id);
        if (other != null && BARREL.equals(id) && !barrelPair.test(key)) return Optional.empty();
        return Optional.of(key);
    }

    public static boolean changedIdentity(ClientLevel level, ContainerKey key, BlockPos changed, BlockState serverState) {
        return changedIdentity(p -> changed.equals(p) ? serverState : loadedState(level, p), key, changed,
                CarpetLargeBarrel.confirmed(level));
    }

    public static boolean changedInChunk(ClientLevel level, ContainerKey key, int chunkX, int chunkZ) {
        return changedInChunk(p -> loadedState(level, p), key, chunkX, chunkZ, CarpetLargeBarrel.confirmed(level));
    }

    static boolean changedInChunk(Function<BlockPos, BlockState> states, ContainerKey key, int chunkX, int chunkZ) {
        return changedInChunk(states, key, chunkX, chunkZ, false);
    }

    static boolean changedInChunk(Function<BlockPos, BlockState> states, ContainerKey key, int chunkX, int chunkZ,
                                  boolean largeBarrel) {
        if (inChunk(key.first(), chunkX, chunkZ) && changedIdentity(states, key, key.first(), largeBarrel)) return true;
        if (key.second() != null) {
            return inChunk(key.second(), chunkX, chunkZ) && changedIdentity(states, key, key.second(), largeBarrel);
        }
        BlockPos other = partner(key.first(), states.apply(key.first()), largeBarrel);
        return other != null && inChunk(other, chunkX, chunkZ) && changedIdentity(states, key, other, largeBarrel);
    }

    static boolean changedIdentity(Function<BlockPos, BlockState> states, ContainerKey key, BlockPos changed) {
        return changedIdentity(states, key, changed, false);
    }

    /** Test only in response to an authoritative update of {@code changed}, not upon unloading. */
    static boolean changedIdentity(Function<BlockPos, BlockState> states, ContainerKey key, BlockPos changed,
                                   boolean largeBarrel) {
        if (key.second() != null) {
            // A packet for either half is sufficient only if that half no longer points back.
            return changedAnchor(key, changed, states.apply(changed));
        }
        BlockPos anchor = key.first();
        BlockState state = states.apply(anchor);
        if (state == null) return false;
        if (!key.blockId().equals(supportedId(state))) return anchor.equals(changed);
        BlockPos other = partner(anchor, state, largeBarrel);
        return other != null && (anchor.equals(changed) || other.equals(changed))
                && reciprocal(anchor, state, other, states.apply(other));
    }

    /** Pending edits are invalidated by a direct server anchor change even if the other half is unavailable. */
    public static boolean changedAnchor(ContainerKey key, BlockPos pos, BlockState state) {
        if (state == null || !key.containsPosition(pos)) return false;
        BlockPos expected = key.first().equals(pos) ? key.second() : key.first();
        return !key.blockId().equals(supportedId(state)) || !Objects.equals(expected, partner(pos, state, expected != null));
    }

    public static boolean changedAnchorInChunk(ClientLevel level, ContainerKey key, int x, int z) {
        return inChunk(key.first(), x, z) && changedAnchor(key, key.first(), loadedState(level, key.first()))
                || key.second() != null && inChunk(key.second(), x, z)
                && changedAnchor(key, key.second(), loadedState(level, key.second()));
    }

    static int slots(ContainerKey key) {
        return key.second() == null ? 27 : 54;
    }

    public static boolean isShulker(ContainerKey key) {
        String id = key.blockId().getPath();
        return "minecraft".equals(key.blockId().getNamespace()) && (id.equals("shulker_box") || id.endsWith("_shulker_box"));
    }

    public static boolean isBarrel(ContainerKey key) {
        return BARREL.equals(key.blockId());
    }

    static boolean inChunk(BlockPos pos, int chunkX, int chunkZ) {
        return pos.getX() >> 4 == chunkX && pos.getZ() >> 4 == chunkZ;
    }

    private static boolean reciprocal(BlockPos anchor, BlockState state, BlockPos other, BlockState adjacent) {
        if (adjacent == null || !adjacent.is(state.getBlock())) return false;
        if (state.is(Blocks.BARREL)) return anchor.equals(partner(other, adjacent, true));
        return adjacent.getValue(ChestBlock.FACING) == state.getValue(ChestBlock.FACING)
                && adjacent.getValue(ChestBlock.TYPE) != state.getValue(ChestBlock.TYPE)
                && anchor.equals(partner(other, adjacent, false));
    }

    private static BlockPos partner(BlockPos pos, BlockState state, boolean largeBarrel) {
        if (state == null) return null;
        if (largeBarrel && state.is(Blocks.BARREL)) return pos.relative(state.getValue(BarrelBlock.FACING).getOpposite());
        if (!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST)) return null;
        ChestType type = state.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) return null;
        Direction facing = state.getValue(ChestBlock.FACING);
        return pos.relative(type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise());
    }

    private static Identifier supportedId(BlockState state) {
        if (state == null || (!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST)
                && !state.is(Blocks.BARREL) && !(state.getBlock() instanceof ShulkerBoxBlock))) return null;
        Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return "minecraft".equals(id.getNamespace()) ? id : null;
    }

    private static boolean hasChunk(ClientLevel level, BlockPos pos) {
        return level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static BlockState loadedState(ClientLevel level, BlockPos pos) {
        return hasChunk(level, pos) ? level.getBlockState(pos) : null;
    }
}
