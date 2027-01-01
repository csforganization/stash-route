package dev.stashroute.client;

import dev.stashroute.storage.ContainerKey;
import dev.stashroute.storage.Rule;
import dev.stashroute.storage.StoredContainer;
import dev.stashroute.storage.WarehouseStore;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/** One local draft. Only an exact, current approved preview can change the bucket. */
final class BatchClassification {
    enum Availability { LIVE, UNLOADED, INVALID }
    enum Disposition { ADD, REMOVE, REPLACE, SAME, UNLOADED, INVALID }
    record Row(ContainerKey key, Disposition disposition, Rule previous) {}
    static final class Preview {
        private final boolean overwrite;
        private final List<Row> rows;
        private final EnumMap<Disposition, Integer> counts = new EnumMap<>(Disposition.class);

        Preview(boolean overwrite, List<Row> rows) {
            this.overwrite = overwrite;
            this.rows = List.copyOf(rows);
            for (Row row : this.rows) counts.merge(row.disposition(), 1, Integer::sum);
        }

        List<Row> rows() { return rows; }
        int additions() { return count(Disposition.ADD); }
        int removals() { return count(Disposition.REMOVE); }
        int replacements() { return count(Disposition.REPLACE); }
        int same() { return count(Disposition.SAME); }
        int unloaded() { return count(Disposition.UNLOADED); }
        int invalid() { return count(Disposition.INVALID); }
        int changes() { return additions() + removals() + replacements(); }
        private int count(Disposition type) { return counts.getOrDefault(type, 0); }
    }
    record UndoResult(int changed, int skipped) {}

    private final WarehouseStore.Bucket bucket;
    private final Rule rule;
    // True means the client observed authoritative evidence of physical identity change.
    private final LinkedHashMap<ContainerKey, Boolean> selected = new LinkedHashMap<>();
    private Set<ContainerKey> displayKeys = Set.of();

    BatchClassification(WarehouseStore.Bucket bucket, Rule rule) {
        this.bucket = bucket;
        this.rule = rule;
    }

    Rule rule() { return rule; }
    int size() { return selected.size(); }
    Set<ContainerKey> selectedKeys() { return displayKeys; }

    void toggle(ContainerKey key) {
        if (selected.remove(key) == null) selected.put(key, false);
        refreshDisplayKeys();
    }

    void replaceSelection(Set<ContainerKey> keys) {
        selected.clear();
        keys.forEach(key -> selected.put(key, false));
        displayKeys = Set.copyOf(keys);
    }

    void invalidate(Predicate<ContainerKey> changed) {
        boolean dirty = false;
        for (var entry : selected.entrySet()) {
            if (!entry.getValue() && changed.test(entry.getKey())) {
                entry.setValue(true);
                dirty = true;
            }
        }
        if (dirty) refreshDisplayKeys();
    }

    private void refreshDisplayKeys() {
        displayKeys = Set.copyOf(selected.entrySet().stream().filter(e -> !e.getValue()).map(e -> e.getKey()).toList());
    }

    Preview preview(boolean overwrite, Function<ContainerKey, Availability> availability) {
        var rows = new ArrayList<Row>(selected.size());
        selected.forEach((key, invalid) -> {
            var entry = bucket.entry(key);
            Rule previous = entry == null ? null : entry.rule();
            var state = invalid ? Availability.INVALID : availability.apply(key);
            var disposition = switch (state) {
                case UNLOADED -> Disposition.UNLOADED;
                case INVALID -> Disposition.INVALID;
                case LIVE -> previous == null ? Disposition.ADD : !overwrite ? Disposition.REMOVE
                        : samePolicy(previous, rule) ? Disposition.SAME : Disposition.REPLACE;
            };
            rows.add(new Row(key, disposition, previous));
        });
        return new Preview(overwrite, rows);
    }

    private static boolean samePolicy(Rule previous, Rule next) {
        return previous.mode() == next.mode() && (next.mode() == Rule.Mode.STACK_SIZE
                ? previous.maxStackSize() == next.maxStackSize() : previous.ids().equals(next.ids()));
    }

    Optional<Undo> apply(Preview shown, Function<ContainerKey, Availability> availability) {
        var current = preview(shown.overwrite, availability);
        if (!shown.rows().equals(current.rows()) || current.changes() == 0) return Optional.empty();
        var changes = new ArrayList<Change>();
        // A distinct rule reference identifies writes from this batch across later inventory scans.
        var applied = new Rule(rule.mode(), rule.ids(), rule.maxStackSize());
        for (var row : current.rows()) {
            switch (row.disposition()) {
                case ADD, REPLACE -> {
                    bucket.classify(row.key(), applied);
                    changes.add(new Change(row.key(), row.previous(), null));
                }
                case REMOVE -> {
                    // Capture the freshest cache at commit, not the one from the preview.
                    var removed = bucket.entry(row.key());
                    bucket.unclassify(row.key());
                    changes.add(new Change(row.key(), row.previous(), removed));
                }
                default -> { }
            }
        }
        return Optional.of(new Undo(bucket, applied, changes));
    }

    private record Change(ContainerKey key, Rule previous, StoredContainer removed) {}

    static final class Undo {
        private final WarehouseStore.Bucket bucket;
        private final Rule applied;
        private List<Change> changes;
        private final Set<ContainerKey> invalid = new HashSet<>();

        private Undo(WarehouseStore.Bucket bucket, Rule applied, List<Change> changes) {
            this.bucket = bucket;
            this.applied = applied;
            this.changes = List.copyOf(changes);
        }

        void invalidate(Predicate<ContainerKey> changed) {
            for (var row : changes) if (changed.test(row.key())) invalid.add(row.key());
        }

        UndoResult restore(Function<ContainerKey, Availability> availability) {
            return restore(availability, key -> false);
        }

        UndoResult restore(Function<ContainerKey, Availability> availability, Predicate<ContainerKey> recoveredPair) {
            int restored = 0;
            for (var row : changes) {
                if (invalid.contains(row.key())) continue;
                var state = availability.apply(row.key());
                // A removed 54-slot key is the proof lost by unclassifying a recovered pair.
                // Never infer a new pair from single barrels, or override unloaded/invalidated anchors.
                if (state != Availability.LIVE && !(state == Availability.INVALID && row.removed() != null
                        && row.key().second() != null && recoveredPair.test(row.key()))) continue;
                if (row.removed() != null) {
                    if (bucket.restoreClassification(row.key(), row.removed())) restored++;
                    continue;
                }
                var entry = bucket.entry(row.key());
                if (entry == null || entry.rule() != applied) continue;
                if (row.previous() == null) {
                    // Removing a classification also removes its cache; never delete a newer scan.
                    if (entry.scanned()) continue;
                    bucket.unclassify(row.key());
                } else {
                    bucket.classify(row.key(), row.previous());
                }
                restored++;
            }
            int skipped = changes.size() - restored;
            changes = List.of();
            invalid.clear();
            return new UndoResult(restored, skipped);
        }
    }
}
