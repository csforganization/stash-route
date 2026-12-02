package dev.stashroute.client;

import dev.stashroute.panel.ItemIdentity;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import net.minecraft.ReportedException;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtAccounterException;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Reads a detached block-material snapshot; never loads a schematic into a level or resolves its entities. */
final class SchematicMaterials {
    enum State { READY, UNSUPPORTED, EMPTY, UNREADABLE, TOO_LARGE }

    record Selection(State state, String name, Map<ItemIdentity, Long> targets, String detail) {
        Selection { targets = Collections.unmodifiableMap(new LinkedHashMap<>(targets)); }
        Selection(State state, String name, Map<ItemIdentity, Long> targets) { this(state, name, targets, ""); }
    }

    private static final long MAX_COMPRESSED_BYTES = 32L << 20;
    private static final long MAX_DECODED_BYTES = 48L << 20;
    private static final long MAX_NBT_HEAP = 96L << 20;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_DIMENSION = 4096;
    private static final int MAX_VOLUME = 8_000_000;
    private static final int MAX_PALETTE = 65_536;
    private static final int MAX_REGIONS = 1024;
    // Litematica uses a pre-flattening conversion below this data version, which we do not reproduce.
    private static final int MIN_DATA_VERSION = 1631;

    private SchematicMaterials() {}

    static Selection read(Path path, HolderLookup.Provider registries) {
        if (path == null || path.getFileName() == null) return result(State.UNREADABLE, "");
        String basename = path.getFileName().toString();
        String extension = basename.toLowerCase(Locale.ROOT);
        boolean litematic = extension.endsWith(".litematic");
        if (!litematic && !extension.endsWith(".nbt")) return failed(State.UNSUPPORTED, basename, "Expected .litematic or vanilla structure .nbt");
        if (registries == null) return result(State.UNREADABLE, basename);
        try {
            var file = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!file.isRegularFile()) return result(State.UNREADABLE, basename);
            if (file.size() > MAX_COMPRESSED_BYTES) return result(State.TOO_LARGE, basename);
            var root = readNbt(path, litematic);
            var blocks = registries.lookup(Registries.BLOCK).orElseThrow(() -> new Reject(State.UNSUPPORTED, "minecraft:block"));
            var amounts = new LinkedHashMap<Item, Long>();
            String name = basename;
            if (litematic) {
                readLitematic(root, blocks, amounts);
                if (root.get("Metadata") instanceof CompoundTag metadata && metadata.get("Name") instanceof StringTag title
                        && !title.value().isBlank()) name = title.value();
            } else readVanilla(root, blocks, amounts);
            if (amounts.isEmpty()) return result(State.EMPTY, name);
            var targets = new LinkedHashMap<ItemIdentity, Long>();
            amounts.forEach((item, amount) -> targets.put(ItemIdentity.of(item.getDefaultInstance()), amount));
            return new Selection(State.READY, name, targets);
        } catch (Reject rejected) {
            return failed(rejected.state, basename, rejected.detail);
        } catch (IOException | ReportedException | IllegalArgumentException | SecurityException | NbtAccounterException invalid) {
            // Vanilla wraps errors raised inside a compound in a reported exception.
            for (Throwable cause = invalid; cause != null; cause = cause.getCause()) {
                if (cause instanceof NbtAccounterException || cause instanceof ByteLimit) return result(State.TOO_LARGE, basename);
            }
            return result(State.UNREADABLE, basename);
        } catch (RuntimeException unavailable) {
            // A registry or item default can disappear on a stalled/disconnected client. Never return a partial draft.
            return result(State.UNREADABLE, basename);
        }
    }

    private static Selection result(State state, String name) { return failed(state, name, ""); }

    private static Selection failed(State state, String name, String detail) {
        return new Selection(state, name, Map.of(), detail);
    }

    private static CompoundTag readNbt(Path path, boolean gzipRequired) throws IOException {
        try (var source = new BufferedInputStream(new BoundedInput(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), MAX_COMPRESSED_BYTES))) {
            source.mark(2);
            boolean gzip = source.read() == 0x1f && source.read() == 0x8b;
            source.reset();
            if (gzipRequired && !gzip) throw new IOException("Not gzip NBT");
            InputStream decoded = gzip ? new GZIPInputStream(source) : source;
            try (var input = new DataInputStream(new BufferedInputStream(new BoundedInput(decoded, MAX_DECODED_BYTES)))) {
                var nbt = NbtIo.read(input, new NbtAccounter(MAX_NBT_HEAP, MAX_DEPTH));
                // Also force the gzip trailer/CRC to be read, and reject additional decoded data.
                if (input.read() != -1) throw new IOException("Trailing NBT data");
                return nbt;
            }
        }
    }

    private static void readLitematic(CompoundTag nbt, HolderGetter<Block> blocks, Map<Item, Long> counts) {
        int version = integer(nbt.get("Version"));
        if (version < 5 || version > 7) throw new Reject(State.UNSUPPORTED, "Version=" + version);
        checkDataVersion(nbt.get("MinecraftDataVersion"), "MinecraftDataVersion");
        var regions = compound(nbt.get("Regions"));
        if (regions.size() > MAX_REGIONS) throw new Reject(State.TOO_LARGE);
        long totalVolume = 0;
        // As in Litematica's whole-file material list, each subregion contributes independently.
        for (var entry : regions.entrySet()) {
            var region = compound(entry.getValue());
            var pos = compound(region.get("Position"));
            integer(pos.get("x"));
            integer(pos.get("y"));
            integer(pos.get("z"));
            var size = compound(region.get("Size"));
            var dims = dimensions(integer(size.get("x")), integer(size.get("y")), integer(size.get("z")), true);
            if ((totalVolume += dims.volume()) > MAX_VOLUME) throw new Reject(State.TOO_LARGE);
            var palette = readPalette(region.get("BlockStatePalette"), blocks);
            if (!(region.get("BlockStates") instanceof LongArrayTag encoded)) throw new Reject(State.UNREADABLE);
            int bits = Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(palette.size() - 1));
            long[] words = encoded.getAsLongArray();
            if (words.length != (dims.volume() * (long) bits + Long.SIZE - 1) / Long.SIZE) throw new Reject(State.UNREADABLE);
            var frequencies = new int[palette.size()];
            long mask = (1L << bits) - 1;
            for (int i = 0; i < dims.volume(); i++) {
                long bit = (long) i * bits;
                int word = (int) (bit >>> 6), shift = (int) (bit & 63);
                long value = words[word] >>> shift;
                if (shift + bits > Long.SIZE) value |= words[word + 1] << (Long.SIZE - shift);
                addState(frequencies, (int) (value & mask));
            }
            accumulate(palette, frequencies, counts);
        }
    }

    private static void readVanilla(CompoundTag nbt, HolderGetter<Block> blocks, Map<Item, Long> counts) {
        checkDataVersion(nbt.get("DataVersion"), "DataVersion");
        var size = vector(nbt.get("size"));
        var dims = dimensions(integer(size.get(0)), integer(size.get(1)), integer(size.get(2)), false);
        if (nbt.contains("palettes")) throw new Reject(State.UNSUPPORTED, "palettes"); // No alternate-palette selection here.
        var contents = list(nbt.get("blocks"));
        if (contents.size() > dims.volume()) throw new Reject(State.UNREADABLE);
        var paletteTag = list(nbt.get("palette"));
        if (contents.isEmpty() && paletteTag.isEmpty()) return; // Vanilla can save a structure with no placed blocks.
        var palette = readPalette(paletteTag, blocks);
        var frequencies = new int[palette.size()];
        var occupied = new BitSet();
        for (Tag tag : contents) {
            var entry = compound(tag);
            var pos = vector(entry.get("pos"));
            int x = integer(pos.get(0)), y = integer(pos.get(1)), z = integer(pos.get(2));
            if (x < 0 || x >= dims.x || y < 0 || y >= dims.y || z < 0 || z >= dims.z) throw new Reject(State.UNREADABLE);
            int point = x + dims.x * (z + dims.z * y);
            if (occupied.get(point)) throw new Reject(State.UNREADABLE);
            occupied.set(point);
            addState(frequencies, integer(entry.get("state")));
        }
        accumulate(palette, frequencies, counts);
    }

    private static void checkDataVersion(Tag tag, String key) {
        if (tag == null) throw new Reject(State.UNSUPPORTED, key);
        int version = integer(tag);
        if (version < MIN_DATA_VERSION || version > SharedConstants.getCurrentVersion().dataVersion().version()) {
            throw new Reject(State.UNSUPPORTED, key + "=" + version);
        }
    }

    private static List<BlockState> readPalette(Tag tag, HolderGetter<Block> blocks) {
        var entries = list(tag);
        if (entries.isEmpty()) throw new Reject(State.UNREADABLE);
        if (entries.size() > MAX_PALETTE) throw new Reject(State.TOO_LARGE);
        var states = new ArrayList<BlockState>(entries.size());
        for (Tag entry : entries) {
            var data = compound(entry);
            if (!(data.get("Name") instanceof StringTag name) || name.value().isBlank()) throw new Reject(State.UNREADABLE);
            var id = Identifier.tryParse(name.value());
            if (id == null) throw new Reject(State.UNSUPPORTED, name.value());
            Block block = blocks.get(ResourceKey.create(Registries.BLOCK, id))
                    .orElseThrow(() -> new Reject(State.UNSUPPORTED, id.toString())).value();
            BlockState state = block.defaultBlockState();
            if (data.contains("Properties")) {
                for (var property : compound(data.get("Properties")).entrySet()) {
                    var definition = block.getStateDefinition().getProperty(property.getKey());
                    if (!(property.getValue() instanceof StringTag value)) throw new Reject(State.UNREADABLE);
                    String description = id + "[" + property.getKey() + "=" + value.value() + "]";
                    if (definition == null) throw new Reject(State.UNSUPPORTED, description);
                    state = setProperty(state, definition, value.value(), description);
                }
            }
            states.add(state);
        }
        return states;
    }

    private static <T extends Comparable<T>> BlockState setProperty(BlockState state, Property<T> property, String value, String description) {
        return state.setValue(property, property.getValue(value).orElseThrow(() -> new Reject(State.UNSUPPORTED, description)));
    }

    private static void accumulate(List<BlockState> palette, int[] frequencies, Map<Item, Long> counts) {
        for (int i = 0; i < frequencies.length; i++) {
            if (frequencies[i] > 0) addMaterial(palette.get(i), frequencies[i], counts);
        }
    }

    private static void addMaterial(BlockState state, int count, Map<Item, Long> counts) {
        var block = state.getBlock();
        if (state.isAir() || block == Blocks.STRUCTURE_VOID || block == Blocks.PISTON_HEAD || block == Blocks.MOVING_PISTON
                || block == Blocks.NETHER_PORTAL || block == Blocks.END_PORTAL || block == Blocks.END_GATEWAY
                || block == Blocks.FIRE || block == Blocks.SOUL_FIRE || block == Blocks.BUBBLE_COLUMN) return;
        if ((block instanceof DoorBlock || block instanceof DoublePlantBlock)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return;
        if (block instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) return;
        if (block == Blocks.WATER || block == Blocks.LAVA) {
            if (state.getValue(LiquidBlock.LEVEL) == 0) addItem(counts, block == Blocks.WATER ? Items.WATER_BUCKET : Items.LAVA_BUCKET, count);
            return;
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED)) {
            addItem(counts, Items.WATER_BUCKET, count);
        }
        if (block instanceof FlowerPotBlock pot) {
            addItem(counts, Blocks.FLOWER_POT.asItem(), count);
            if (pot.getPotted() != Blocks.AIR) {
                var potted = pot.getPotted().asItem();
                if (potted == Items.AIR) throw missingMaterial(block);
                addItem(counts, potted, count);
            }
            return;
        }
        int multiplier = block instanceof SlabBlock && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE ? 2
                : block instanceof SnowLayerBlock ? state.getValue(SnowLayerBlock.LAYERS) : 1;
        if (state.hasProperty(BlockStateProperties.CANDLES)) multiplier = state.getValue(BlockStateProperties.CANDLES);
        if (state.hasProperty(BlockStateProperties.PICKLES)) multiplier = state.getValue(BlockStateProperties.PICKLES);
        if (state.hasProperty(BlockStateProperties.EGGS)) multiplier = state.getValue(BlockStateProperties.EGGS);
        var item = block == Blocks.FARMLAND ? Blocks.DIRT.asItem() : block.asItem();
        if (item == Items.AIR) throw missingMaterial(block);
        addItem(counts, item, (long) count * multiplier);
    }

    private static Reject missingMaterial(Block block) {
        // Only the explicit non-item states above can be omitted. Unknown build costs invalidate the whole import.
        return new Reject(State.UNSUPPORTED, block.builtInRegistryHolder().key().identifier().toString());
    }

    private static void addItem(Map<Item, Long> counts, Item item, long count) {
        counts.merge(item, count, Long::sum);
    }

    private static CompoundTag compound(Tag tag) {
        if (tag instanceof CompoundTag value) return value;
        throw new Reject(State.UNREADABLE);
    }

    private static ListTag list(Tag tag) {
        if (tag instanceof ListTag value) return value;
        throw new Reject(State.UNREADABLE);
    }

    private static ListTag vector(Tag tag) {
        var result = list(tag);
        if (result.size() != 3) throw new Reject(State.UNREADABLE);
        return result;
    }

    private static int integer(Tag tag) {
        if (tag instanceof IntTag value) return value.value();
        throw new Reject(State.UNREADABLE);
    }

    private static void addState(int[] frequencies, int id) {
        if (id < 0 || id >= frequencies.length) throw new Reject(State.UNREADABLE);
        frequencies[id]++;
    }

    private record Dimensions(int x, int y, int z, int volume) {}

    private static Dimensions dimensions(int x, int y, int z, boolean signed) {
        if (!signed && (x < 0 || y < 0 || z < 0) || signed && (x == 0 || y == 0 || z == 0)) {
            throw new Reject(State.UNREADABLE);
        }
        long dx = Math.abs((long) x), dy = Math.abs((long) y), dz = Math.abs((long) z);
        if (dx > MAX_DIMENSION || dy > MAX_DIMENSION || dz > MAX_DIMENSION || dx * dy * dz > MAX_VOLUME) {
            throw new Reject(State.TOO_LARGE);
        }
        return new Dimensions((int) dx, (int) dy, (int) dz, (int) (dx * dy * dz));
    }

    private static final class Reject extends RuntimeException {
        private final State state;
        private final String detail;
        Reject(State state) { this(state, ""); }
        Reject(State state, String detail) {
            super(null, null, false, false);
            this.state = state;
            this.detail = detail;
        }
    }

    private static final class ByteLimit extends IOException {}

    private static final class BoundedInput extends FilterInputStream {
        private long left;
        BoundedInput(InputStream in, long limit) { super(in); left = limit; }

        @Override public int read() throws IOException {
            int value = super.read();
            if (value != -1) consume(1);
            return value;
        }

        @Override public int read(byte[] bytes, int start, int length) throws IOException {
            int count = super.read(bytes, start, (int) Math.min(length, left + 1));
            if (count > 0) consume(count);
            return count;
        }

        @Override public long skip(long length) throws IOException {
            long count = super.skip(Math.min(length, left + 1));
            consume(count);
            return count;
        }

        private void consume(long count) throws IOException {
            left -= count;
            if (left < 0) throw new ByteLimit();
        }
    }
}
