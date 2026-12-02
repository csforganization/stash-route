package dev.stashroute.storage;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.stashroute.panel.ItemIdentity;
import dev.stashroute.panel.ProjectionRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/** One editable, persistent preparation list per world and dimension. Never reads or writes warehouse cache files. */
public final class PreparationDraftStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int FORMAT = 1, MAX_NAME_LENGTH = 256, MAX_ENTRIES = 8192;
    private static final int MAX_COMPRESSED_BYTES = 4 * 1024 * 1024;
    private static final long MAX_DECODED_BYTES = 8L * 1024 * 1024;
    private static final ProjectionRequest EMPTY = new ProjectionRequest("", Map.of(), false, false);

    private record Target(ItemStack stack, long amount) {}
    private record SaveImage(int format, StorageScope scope, String name, boolean singleItem, boolean craft,
                             List<Target> entries, String warehouse) {}

    private static final Codec<StorageScope> SCOPE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("world").forGetter(StorageScope::world),
            Identifier.CODEC.fieldOf("dimension").forGetter(StorageScope::dimension)
    ).apply(instance, StorageScope::new));
    private static final Codec<Target> TARGET = RecordCodecBuilder.create(instance -> instance.group(
            ItemStack.CODEC.fieldOf("stack").forGetter(Target::stack),
            Codec.LONG.fieldOf("amount").forGetter(Target::amount)
    ).apply(instance, Target::new));
    private static final Codec<SaveImage> IMAGE = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("format").forGetter(SaveImage::format),
            SCOPE.fieldOf("scope").forGetter(SaveImage::scope),
            Codec.STRING.fieldOf("name").forGetter(SaveImage::name),
            Codec.BOOL.fieldOf("singleItem").forGetter(SaveImage::singleItem),
            Codec.BOOL.fieldOf("craft").forGetter(SaveImage::craft),
            TARGET.listOf(0, MAX_ENTRIES).fieldOf("entries").forGetter(SaveImage::entries),
            Codec.STRING.optionalFieldOf("warehouse", "").forGetter(SaveImage::warehouse)
    ).apply(instance, SaveImage::new));

    private final Path directory;

    public PreparationDraftStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory").toAbsolutePath().normalize();
    }

    public Draft open(StorageScope scope, HolderLookup.Provider registries) {
        Objects.requireNonNull(scope, "scope");
        var ops = Objects.requireNonNull(registries, "registries").createSerializationContext(NbtOps.INSTANCE);
        var name = HexFormat.of().formatHex(hash((scope.world() + '\0' + scope.dimension())
                .getBytes(StandardCharsets.UTF_8))) + ".draft.nbt";
        return new Draft(directory.resolve(name), scope, ops);
    }

    /** Owned by the client thread. All returned requests are immutable snapshots, independent of later saves. */
    public static final class Draft {
        private final Path file;
        private final StorageScope scope;
        private final RegistryOps<Tag> ops;
        private ProjectionRequest request = EMPTY;
        private byte[] observedHash;
        private boolean readOnly;

        private Draft(Path file, StorageScope scope, RegistryOps<Tag> ops) {
            this.file = file;
            this.scope = scope;
            this.ops = ops;
            try {
                var bytes = readBytes(file);
                if (bytes == null) return;
                var root = NbtIo.readCompressed(new ByteArrayInputStream(bytes), NbtAccounter.create(MAX_DECODED_BYTES));
                var image = IMAGE.parse(ops, root).getOrThrow();
                if (image.format() != FORMAT || !scope.equals(image.scope())) {
                    throw new IOException("Unrecognized draft format or mismatched scope");
                }
                request = toRequest(image);
                observedHash = hash(bytes);
            } catch (IOException | RuntimeException failure) {
                protect("Could not read preparation draft", failure);
            }
        }

        public ProjectionRequest request() { return request; }
        public boolean readOnly() { return readOnly; }

        /** Commits both memory and disk after an atomic replacement. Failure leaves the prior draft in place. */
        public boolean save(ProjectionRequest replacement) {
            if (readOnly) return false;
            Path temporary = null;
            try {
                var image = toImage(scope, Objects.requireNonNull(replacement, "replacement"));
                var encoded = IMAGE.encodeStart(ops, image).getOrThrow();
                if (!(encoded instanceof CompoundTag root) || root.sizeInBytes() < 0 || root.sizeInBytes() > MAX_DECODED_BYTES) {
                    throw new IOException("Preparation draft exceeds the decoded size limit");
                }
                Files.createDirectories(file.getParent());
                if (!Files.isDirectory(file.getParent(), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Preparation directory is not a real directory");
                }
                temporary = Files.createTempFile(file.getParent(), ".preparation-", ".tmp");
                NbtIo.writeCompressed(root, temporary);
                try (var channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) { channel.force(true); }
                byte[] nextHash = hash(Objects.requireNonNull(readBytes(temporary)));
                if (!stillCurrent()) return false;
                // As with warehouse writes, never fall back to a non-atomic copy or overwrite.
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                observedHash = nextHash;
                request = replacement;
                return true;
            } catch (IOException | RuntimeException failure) {
                LOGGER.warn("Could not save preparation draft {}; previous draft retained", file, failure);
                return false;
            } finally {
                if (temporary != null) {
                    try {
                        Files.deleteIfExists(temporary);
                    } catch (IOException failure) {
                        LOGGER.warn("Could not remove preparation temporary file {}", temporary, failure);
                    }
                }
            }
        }

        private boolean stillCurrent() {
            try {
                var bytes = readBytes(file);
                if (Arrays.equals(observedHash, bytes == null ? null : hash(bytes))) return true;
                protect("Preparation draft changed on disk; reopen before editing", null);
            } catch (IOException | RuntimeException failure) {
                protect("Could not verify preparation draft before saving", failure);
            }
            return false;
        }

        private void protect(String message, Throwable failure) {
            readOnly = true;
            if (failure == null) LOGGER.warn("{}: {}; original file retained", message, file);
            else LOGGER.warn("{}: {}; original file retained", message, file, failure);
        }
    }

    private static ProjectionRequest toRequest(SaveImage image) {
        validateSize(image.name(), image.entries().size(), image.warehouse());
        var rows = new LinkedHashMap<ItemIdentity, Long>();
        long total = 0;
        for (var entry : image.entries()) {
            if (entry.stack().isEmpty() || entry.stack().getCount() != 1 || entry.amount() <= 0) {
                throw new IllegalArgumentException("Invalid preparation draft row");
            }
            total = Math.addExact(total, entry.amount());
            if (rows.putIfAbsent(ItemIdentity.of(entry.stack()), entry.amount()) != null) {
                throw new IllegalArgumentException("Duplicate material in preparation draft");
            }
        }
        return new ProjectionRequest(image.name(), rows, image.singleItem(), image.craft(), image.warehouse());
    }

    private static SaveImage toImage(StorageScope scope, ProjectionRequest request) {
        validateSize(request.name(), request.targets().size(), request.warehouseId());
        var rows = new ArrayList<Target>(request.targets().size());
        long total = 0;
        for (var entry : request.targets().entrySet()) {
            total = Math.addExact(total, entry.getValue());
            rows.add(new Target(entry.getKey().stack(), entry.getValue()));
        }
        return new SaveImage(FORMAT, scope, request.name(), request.singleItem(), request.craft(), List.copyOf(rows), request.warehouseId());
    }

    private static void validateSize(String name, int entries, String warehouse) {
        if (name.length() > MAX_NAME_LENGTH || warehouse.length() > MAX_NAME_LENGTH || entries > MAX_ENTRIES) {
            throw new IllegalArgumentException("Preparation draft has too many materials or too long a name");
        }
    }

    private static byte[] readBytes(Path path) throws IOException {
        if (Files.isSymbolicLink(path.getParent())) throw new IOException("Preparation directory is a symbolic link");
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException missing) {
            return null;
        }
        if (!attributes.isRegularFile() || attributes.size() > MAX_COMPRESSED_BYTES) {
            throw new IOException("Preparation draft must be a regular file of bounded size");
        }
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var bytes = in.readNBytes(MAX_COMPRESSED_BYTES + 1);
            if (bytes.length > MAX_COMPRESSED_BYTES) throw new IOException("Preparation draft exceeds the file size limit");
            return bytes;
        }
    }

    private static byte[] hash(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError("JVM lacks SHA-256", impossible);
        }
    }
}
