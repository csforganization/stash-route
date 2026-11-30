package dev.stashroute.storage;

import java.util.Optional;
import java.util.function.Function;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/** Recognizes physical vanilla storage blocks without asking the client to load a chunk. */
public final class ContainerResolver {
    private static final Identifier CHEST = Identifier.withDefaultNamespace("chest");
    private static final Identifier TRAPPED_CHEST = Identifier.withDefaultNamespace("trapped_chest");

    private ContainerResolver() {}

    public static Optional<ContainerKey> resolve(ClientLevel level, BlockPos pos) {
        return resolveLoadedState(p -> loadedState(level, p), pos);
    }

    /** Loaded is an availability filter, not evidence that an unloaded block was removed. */
    public static boolean isLoaded(ClientLevel level, ContainerKey key) {
        return hasChunk(level, key.first()) || (key.second() != null && hasChunk(level, key.second()));
    }

    public static boolean allChunksLoaded(ClientLevel level, ContainerKey key) {
        return hasChunk(level, key.first()) && (key.second() == null || hasChunk(level, key.second()));
    }

    static Optional<ContainerKey> resolveLoadedState(Function<BlockPos, BlockState> states, BlockPos pos) {
        BlockState state = states.apply(pos);
        Identifier id = supportedId(state);
        if (id == null) {
            return Optional.empty();
        }
        BlockPos other = partner(pos, state);
        if (other != null && !reciprocal(states, pos, state, other)) {
            return Optional.empty();
        }
        return Optional.of(new ContainerKey(pos, other, id));
    }

    static boolean changedIdentity(ClientLevel level, ContainerKey key, BlockPos changed, BlockState serverState) {
        return changedIdentity(p -> changed.equals(p) ? serverState : loadedState(level, p), key, changed);
    }

    static boolean changedInChunk(ClientLevel level, ContainerKey key, int chunkX, int chunkZ) {
        return changedInChunk(p -> loadedState(level, p), key, chunkX, chunkZ);
    }

    static boolean changedInChunk(Function<BlockPos, BlockState> states, ContainerKey key, int chunkX, int chunkZ) {
        if (inChunk(key.first(), chunkX, chunkZ) && changedIdentity(states, key, key.first())) {
            return true;
        }
        if (key.second() != null) {
            return inChunk(key.second(), chunkX, chunkZ) && changedIdentity(states, key, key.second());
        }
        if (!canCombine(key)) {
            return false;
        }
        BlockState state = states.apply(key.first());
        BlockPos other = state == null ? null : partner(key.first(), state);
        return other != null && inChunk(other, chunkX, chunkZ) && changedIdentity(states, key, other);
    }

    /** Test only in response to an authoritative update of {@code changed}, not upon unloading. */
    static boolean changedIdentity(Function<BlockPos, BlockState> states, ContainerKey key, BlockPos changed) {
        if (key.second() != null) {
            if (!key.containsPosition(changed)) {
                return false;
            }
            BlockState updated = states.apply(changed);
            if (updated == null) {
                return false;
            }
            BlockPos expected = key.first().equals(changed) ? key.second() : key.first();
            // Do not delete from the other half's client-predicted state. A server packet for that
            // half can supply its own evidence later. Full resolution still requires reciprocity.
            return !key.blockId().equals(supportedId(updated)) || !expected.equals(partner(changed, updated));
        }
        BlockPos anchor = key.first();
        BlockState state = states.apply(anchor);
        if (state == null) {
            return false;
        }
        if (!key.blockId().equals(supportedId(state))) {
            return anchor.equals(changed);
        }
        BlockPos other = partner(anchor, state);
        return other != null && (anchor.equals(changed) || other.equals(changed)) && reciprocal(states, anchor, state, other);
    }

    /** Pending edits are invalidated by a direct server anchor change even if the other half is unavailable. */
    public static boolean changedAnchor(ContainerKey key, BlockPos pos, BlockState state) {
        if (state == null || !key.containsPosition(pos)) return false;
        BlockPos expected = key.first().equals(pos) ? key.second() : key.first();
        return !key.blockId().equals(supportedId(state)) || !java.util.Objects.equals(expected, partner(pos, state));
    }

    public static boolean changedAnchorInChunk(ClientLevel level, ContainerKey key, int x, int z) {
        return inChunk(key.first(), x, z) && changedAnchor(key, key.first(), loadedState(level, key.first()))
                || key.second() != null && inChunk(key.second(), x, z)
                && changedAnchor(key, key.second(), loadedState(level, key.second()));
    }

    static int slots(ContainerKey key) {
        return key.second() == null ? 27 : 54;
    }

    static boolean isShulker(ContainerKey key) {
        String id = key.blockId().getPath();
        return "minecraft".equals(key.blockId().getNamespace()) && (id.equals("shulker_box") || id.endsWith("_shulker_box"));
    }

    static boolean canCombine(ContainerKey key) {
        return key.blockId().equals(CHEST) || key.blockId().equals(TRAPPED_CHEST);
    }

    static boolean inChunk(BlockPos pos, int chunkX, int chunkZ) {
        return pos.getX() >> 4 == chunkX && pos.getZ() >> 4 == chunkZ;
    }

    private static boolean reciprocal(Function<BlockPos, BlockState> states, BlockPos anchor, BlockState state, BlockPos other) {
        BlockState adjacent = states.apply(other);
        return adjacent != null && adjacent.is(state.getBlock())
                && adjacent.getValue(ChestBlock.FACING) == state.getValue(ChestBlock.FACING)
                && adjacent.getValue(ChestBlock.TYPE) != state.getValue(ChestBlock.TYPE)
                && anchor.equals(partner(other, adjacent));
    }

    private static BlockPos partner(BlockPos pos, BlockState state) {
        if (!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST)) {
            return null;
        }
        ChestType type = state.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) {
            return null;
        }
        Direction facing = state.getValue(ChestBlock.FACING);
        return pos.relative(type == ChestType.LEFT ? facing.getClockWise() : facing.getCounterClockWise());
    }

    private static Identifier supportedId(BlockState state) {
        if (state == null || (!state.is(Blocks.CHEST) && !state.is(Blocks.TRAPPED_CHEST)
                && !state.is(Blocks.BARREL) && !(state.getBlock() instanceof ShulkerBoxBlock))) {
            return null;
        }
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
