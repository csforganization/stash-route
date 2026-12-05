package dev.stashroute.storage;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/** Registry-aware local warehouse files. Open one bucket per active scope on the client thread. */
public final class WarehouseStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int FORMAT = 1;
    private static final long MAX_READ_BYTES = 128L * 1024 * 1024;
    private static final long RETRY_DELAY_NANOS = 10_000_000_000L;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("stashroute-storage-writer").factory());
    private static final Codec<StorageScope> SCOPE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("world").forGetter(StorageScope::world),
            Identifier.CODEC.fieldOf("dimension").forGetter(StorageScope::dimension)
    ).apply(instance, StorageScope::new));
    private static final Codec<ContainerKey> KEY = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("first").forGetter(ContainerKey::first),
            BlockPos.CODEC.optionalFieldOf("second").forGetter(key -> Optional.ofNullable(key.second())),
            Identifier.CODEC.fieldOf("block").forGetter(ContainerKey::blockId)
    ).apply(instance, (first, second, id) -> new ContainerKey(first, second.orElse(null), id)));
    private static final Codec<Set<Identifier>> IDS = Identifier.CODEC.listOf().xmap(Set::copyOf,
            ids -> ids.stream().sorted().toList());
    private static final Codec<Rule> RULE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.xmap(Rule.Mode::valueOf, Rule.Mode::name).fieldOf("mode").forGetter(Rule::mode),
            IDS.fieldOf("ids").forGetter(Rule::ids),
            Codec.INT.fieldOf("maxStackSize").forGetter(Rule::maxStackSize)
    ).apply(instance, Rule::new));
    private static final Codec<List<Region>> REGIONS = RecordCodecBuilder.<Region>create(instance -> instance.group(
            Codec.STRING.fieldOf("id").forGetter(Region::id), Codec.STRING.fieldOf("name").forGetter(Region::name),
            Codec.INT.fieldOf("minX").forGetter(Region::minX), Codec.INT.fieldOf("minZ").forGetter(Region::minZ),
            Codec.INT.fieldOf("maxX").forGetter(Region::maxX), Codec.INT.fieldOf("maxZ").forGetter(Region::maxZ)
    ).apply(instance, Region::new)).listOf();
    private static final Codec<List<ItemStack>> SLOTS = ItemStack.OPTIONAL_CODEC.listOf();

    private final Path directory;

    public WarehouseStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
    }

    /** Close/flush an old bucket before opening it again, so the new registry context reads its final save. */
    public Bucket open(StorageScope scope, HolderLookup.Provider registries) {
        Objects.requireNonNull(scope, "scope");
        var bucket = new Bucket(directory.resolve(fileName(scope)), scope,
                Objects.requireNonNull(registries, "registries").createSerializationContext(NbtOps.INSTANCE));
        bucket.read();
        return bucket;
    }

    private static String fileName(StorageScope scope) {
        try {
            byte[] bytes = (scope.world() + '\0' + scope.dimension()).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)) + ".nbt";
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError("JVM lacks SHA-256", impossible);
        }
    }

    /** Single-scope cache; all calls except the private writer task are on the client thread. */
    public static final class Bucket {
        private final Path file;
        private final StorageScope scope;
        private final DynamicOps<Tag> ops;
        private final Map<ContainerKey, StoredContainer> containers = new LinkedHashMap<>();
        private final Map<String, Region> regions = new LinkedHashMap<>();
        private final Map<BlockPos, Set<ContainerKey>> keysByPosition = new HashMap<>();
        private final Map<Long, Set<ContainerKey>> keysByChunk = new HashMap<>();
        private long revision;
        private CarpetLargeBarrel.State largeBarrels = CarpetLargeBarrel.State.UNKNOWN;
        private long visibilityRevision;
        private long viewRevision = -1;
        private Map<ContainerKey, StoredContainer> visibleEntries = Map.of();
        private long persistedRevision;
        private PendingWrite pending;
        private Long lastWriteFailure;
        private boolean protectedFile;

        private Bucket(Path file, StorageScope scope, DynamicOps<Tag> ops) {
            this.file = file;
            this.scope = scope;
            this.ops = ops;
        }

        public Map<ContainerKey, StoredContainer> entries() {
            long current = revision();
            if (viewRevision == current) return visibleEntries;
            var visible = new LinkedHashMap<ContainerKey, StoredContainer>();
            containers.forEach((key, value) -> {
                if (visible(key)) visible.put(key, value);
            });
            visibleEntries = Collections.unmodifiableMap(visible);
            viewRevision = current;
            return visibleEntries;
        }

        /** Changes when a server-backed snapshot, classification, region or visibility changes. */
        public long revision() { return revision + visibilityRevision; }

        /** Returns the current immutable classified snapshot, or null if the key is not classified. */
        public StoredContainer entry(ContainerKey key) {
            return visible(key) ? containers.get(key) : null;
        }

        private boolean visible(ContainerKey key) {
            if (!ContainerResolver.isBarrel(key)) return true;
            if (key.second() != null) return largeBarrels.paired();
            // During recovery a recorded pair shadows its single keys in the view, never on disk.
            return largeBarrels != CarpetLargeBarrel.State.RECOVERED
                    || keysByPosition.getOrDefault(key.first(), Set.of()).stream().noneMatch(
                            pair -> pair.second() != null && ContainerResolver.isBarrel(pair));
        }

        boolean hasStoredPair(ContainerKey key) {
            return key.second() != null && containers.containsKey(key);
        }

        void observeLargeBarrelRule(CarpetLargeBarrel.State rule, java.util.function.Predicate<ContainerKey> confirmedPair) {
            if (rule == CarpetLargeBarrel.State.ENABLED || rule == CarpetLargeBarrel.State.DISABLED) {
                // Unknown or recovered topology is not a persistent deletion authority.
                for (ContainerKey key : List.copyOf(containers.keySet())) {
                    if (ContainerResolver.isBarrel(key) && (rule.paired()
                            ? key.second() == null && confirmedPair.test(key) : key.second() != null)) unclassify(key);
                }
            }
            if (largeBarrels != rule) {
                largeBarrels = rule;
                visibilityRevision++;
            }
        }

        public List<Region> regions() {
            return List.copyOf(regions.values());
        }

        public void putRegion(Region region) {
            if (!region.equals(regions.put(region.id(), region))) {
                revision++;
            }
        }

        public void removeRegion(String id) {
            if (regions.remove(id) != null) {
                revision++;
            }
        }

        public void classify(ContainerKey key, Rule rule) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(rule, "rule");
            StoredContainer previous = containers.get(key);
            if (previous == null) {
                containers.put(key, new StoredContainer(rule, null, 0));
                index(key, true);
                revision++;
            } else if (!previous.rule().equals(rule)) {
                containers.put(key, previous.withRule(rule));
                revision++;
            }
        }

        public void unclassify(ContainerKey key) {
            if (containers.remove(key) != null) {
                index(key, false);
                revision++;
            }
        }

        /** Restores a batch-removed classification and its original cache, without replacing a newer entry. */
        public boolean restoreClassification(ContainerKey key, StoredContainer removed) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(removed, "removed");
            if (containers.putIfAbsent(key, removed) != null) return false;
            index(key, true);
            revision++;
            return true;
        }

        /** A snapshot may update an existing classification, but cannot establish one. */
        public void saveSnapshot(ContainerKey key, List<ItemStack> slots) {
            saveSnapshot(key, slots, System.currentTimeMillis());
        }

        void saveSnapshot(ContainerKey key, List<ItemStack> slots, long scannedAtMillis) {
            StoredContainer previous = containers.get(key);
            if (previous == null) {
                return;
            }
            Objects.requireNonNull(slots, "slots");
            if (slots.size() != ContainerResolver.slots(key)) {
                throw new IllegalArgumentException("Unexpected storage snapshot size: " + slots.size());
            }
            containers.put(key, new StoredContainer(previous.rule(), slots, scannedAtMillis));
            revision++;
        }

        /** Explicit persistence boundary for scope changes, shutdown and tests. */
        public void flush() {
            settle();
            if (!protectedFile && revision != persistedRevision) {
                startWrite();
                settle();
            }
        }

        /** Submit an immutable save image without blocking the game's packet or client tick handlers. */
        public void requestFlush() {
            settleCompletedWrite();
            if (!protectedFile && pending == null && revision != persistedRevision
                    && (lastWriteFailure == null || System.nanoTime() - lastWriteFailure >= RETRY_DELAY_NANOS)) {
                startWrite();
            }
        }

        /** Nonblocking status for a local persistence warning; the in-memory bucket is still usable. */
        public boolean persistenceFailed() {
            settleCompletedWrite();
            return protectedFile || lastWriteFailure != null;
        }

        private void settleCompletedWrite() {
            if (pending != null && pending.done().isDone()) {
                settle();
            }
        }

        boolean contains(ContainerKey key) {
            return entry(key) != null;
        }

        Rule ruleFor(ContainerKey key) {
            StoredContainer stored = entry(key);
            return stored == null ? null : stored.rule();
        }

        Set<ContainerKey> keysAt(BlockPos position) {
            return Set.copyOf(keysByPosition.getOrDefault(position, Set.of()));
        }

        /** Returns a detached, deduplicated set from chunks covering inclusive X/Z block bounds. */
        public Set<ContainerKey> keysInChunksCovering(int minBlockX, int minBlockZ, int maxBlockX, int maxBlockZ) {
            Set<ContainerKey> result = new HashSet<>();
            int minChunkZ = minBlockZ >> 4;
            int maxChunkZ = maxBlockZ >> 4;
            int minChunkX = minBlockX >> 4, maxChunkX = maxBlockX >> 4;
            if (minBlockX > maxBlockX || minBlockZ > maxBlockZ) return result;
            long columns = (1L + maxChunkX - minChunkX) * (1L + maxChunkZ - minChunkZ);
            if (columns > keysByChunk.size()) {
                keysByChunk.forEach((id, keys) -> {
                    int x = (int) (id >> 32), z = id.intValue();
                    if (x >= minChunkX && x <= maxChunkX && z >= minChunkZ && z <= maxChunkZ) result.addAll(keys);
                });
                return result;
            }
            for (int x = minChunkX; x <= maxChunkX; x++) {
                for (int z = minChunkZ; z <= maxChunkZ; z++) {
                    addChunkKeys(result, x, z);
                }
            }
            return result;
        }

        Set<ContainerKey> keysNearChunk(int x, int z) {
            Set<ContainerKey> result = new HashSet<>();
            addChunkKeys(result, x, z);
            addChunkKeys(result, x - 1, z);
            addChunkKeys(result, x + 1, z);
            addChunkKeys(result, x, z - 1);
            addChunkKeys(result, x, z + 1);
            return result;
        }

        private void addChunkKeys(Set<ContainerKey> to, int x, int z) {
            to.addAll(keysByChunk.getOrDefault(chunkId(x, z), Set.of()));
        }

        private void index(ContainerKey key, boolean add) {
            indexPosition(key, key.first(), add);
            if (key.second() != null) {
                indexPosition(key, key.second(), add);
            }
        }

        private void indexPosition(ContainerKey key, BlockPos pos, boolean add) {
            indexKey(keysByPosition, pos, key, add);
            indexKey(keysByChunk, chunkId(pos.getX() >> 4, pos.getZ() >> 4), key, add);
        }

        private static <T> void indexKey(Map<T, Set<ContainerKey>> index, T place, ContainerKey key, boolean add) {
            if (add) {
                index.computeIfAbsent(place, ignored -> new HashSet<>()).add(key);
            } else {
                Set<ContainerKey> at = index.get(place);
                if (at != null && at.remove(key) && at.isEmpty()) {
                    index.remove(place);
                }
            }
        }

        private static long chunkId(int x, int z) {
            return ((long) x << 32) | (z & 0xffff_ffffL);
        }

        private void startWrite() {
            var snapshot = new SaveImage(new LinkedHashMap<>(containers), List.copyOf(regions.values()));
            pending = new PendingWrite(revision, CompletableFuture.supplyAsync(() -> write(snapshot), WRITER));
        }

        private void settle() {
            if (pending == null) {
                return;
            }
            PendingWrite completed = pending;
            pending = null;
            try {
                if (completed.done().join()) {
                    persistedRevision = completed.revision();
                    lastWriteFailure = null;
                } else {
                    lastWriteFailure = System.nanoTime();
                }
            } catch (CompletionException failure) {
                lastWriteFailure = System.nanoTime();
                LOGGER.warn("StashRoute warehouse writer stopped while saving {}; previous file retained", file, failure);
            }
        }

        private void read() {
            if (Files.notExists(file)) {
                return;
            }
            try {
                CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(MAX_READ_BYTES));
                if (read(Codec.INT, root.get("format")) != FORMAT || !scope.equals(read(SCOPE, root.get("scope")))) {
                    throw new IOException("Unrecognized warehouse format or mismatched scope");
                }
                List<Region> savedRegions = read(REGIONS, root.get("regions"));
                Tag rawEntries = root.get("containers");
                if (!(rawEntries instanceof ListTag listed)) {
                    throw new IOException("Missing warehouse container list");
                }
                for (Region region : savedRegions) {
                    regions.put(region.id(), region);
                }
                int entry = 0;
                for (Tag raw : listed) {
                    try {
                        readContainer(raw);
                    } catch (RuntimeException failure) {
                        protectedFile = true;
                        LOGGER.warn("Could not decode StashRoute container {} in {}; keeping the original file read-only",
                                entry, file, failure);
                    }
                    entry++;
                }
            } catch (IOException | RuntimeException failure) {
                protectedFile = true;
                LOGGER.warn("Could not read StashRoute warehouse {}; keeping the original file read-only", file, failure);
            }
        }

        private void readContainer(Tag raw) {
            if (!(raw instanceof CompoundTag tag)) {
                throw new IllegalArgumentException("Expected container compound tag");
            }
            ContainerKey key = read(KEY, tag.get("key"));
            Rule rule = read(RULE, tag.get("rule"));
            if (containers.containsKey(key)) {
                throw new IllegalArgumentException("Duplicate container: " + key);
            }
            containers.put(key, new StoredContainer(rule, null, 0));
            index(key, true);
            Tag items = tag.get("slots");
            if (items != null) {
                List<ItemStack> slots = read(SLOTS, items);
                if (slots.size() != ContainerResolver.slots(key)) {
                    throw new IllegalArgumentException("Unexpected storage snapshot size: " + slots.size());
                }
                containers.put(key, new StoredContainer(rule, slots, read(Codec.LONG, tag.get("scannedAtMillis"))));
            }
        }

        private boolean write(SaveImage snapshot) {
            Path temporary = null;
            try {
                CompoundTag root = new CompoundTag();
                root.put("format", encode(Codec.INT, FORMAT));
                root.put("scope", encode(SCOPE, scope));
                root.put("regions", encode(REGIONS, snapshot.regions()));
                ListTag listed = new ListTag();
                for (var entry : snapshot.containers().entrySet()) {
                    var tag = new CompoundTag();
                    var container = entry.getValue();
                    tag.put("key", encode(KEY, entry.getKey()));
                    tag.put("rule", encode(RULE, container.rule()));
                    if (container.scanned()) {
                        tag.put("slots", encode(SLOTS, container.slots()));
                        tag.put("scannedAtMillis", encode(Codec.LONG, container.scannedAtMillis()));
                    }
                    listed.add(tag);
                }
                root.put("containers", listed);
                Files.createDirectories(file.getParent());
                temporary = Files.createTempFile(file.getParent(), ".stashroute-", ".tmp");
                NbtIo.writeCompressed(root, temporary);
                replaceWithReadableImage(temporary, file, MAX_READ_BYTES);
                return true;
            } catch (IOException | RuntimeException failure) {
                LOGGER.warn("Could not save StashRoute warehouse {}; the previous file was not replaced", file, failure);
                return false;
            } finally {
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (IOException failure) {
                        LOGGER.warn("Could not remove temporary StashRoute file {}", temporary, failure);
                    }
                }
            }
        }

        private <T> T read(Codec<T> codec, Tag input) {
            return codec.parse(ops, Objects.requireNonNull(input, "Missing required tag")).getOrThrow();
        }

        private <T> Tag encode(Codec<T> codec, T value) {
            return codec.encodeStart(ops, value).getOrThrow();
        }
    }

    static void replaceWithReadableImage(Path temporary, Path file, long readBudget) throws IOException {
        // Use the reader's actual accounting, including NBT nesting and on-disk list encodings.
        NbtIo.readCompressed(temporary, NbtAccounter.create(readBudget));
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    private record PendingWrite(long revision, CompletableFuture<Boolean> done) {}
    private record SaveImage(Map<ContainerKey, StoredContainer> containers, List<Region> regions) {}
}
