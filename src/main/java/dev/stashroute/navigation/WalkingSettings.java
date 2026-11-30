package dev.stashroute.navigation;

import baritone.api.Settings;
import baritone.api.utils.SettingsUtil;
import java.util.ArrayList;
import java.util.List;

/** A client-thread lease over only the Baritone settings required for a transport-only goto. */
public final class WalkingSettings implements AutoCloseable {
    // The supported Baritone synchronizes save() on SettingsUtil.class, as does this lease.
    private static WalkingSettings active;
    private final Settings settings;
    private final List<Change<?>> changes = new ArrayList<>();
    private boolean saveRequested;

    private WalkingSettings(Settings settings) { this.settings = settings; }

    static WalkingSettings acquire(Settings s) {
        synchronized (SettingsUtil.class) {
            if (active != null) throw new IllegalStateException("Baritone walking settings already leased");
            var lease = new WalkingSettings(s);
            active = lease;
            lease.set(s.allowBreak, false);
            lease.set(s.allowBreakAnyway, List.of());
            lease.set(s.allowPlace, false);
            lease.set(s.allowPlaceInFluidsSource, false);
            lease.set(s.allowPlaceInFluidsFlow, false);
            lease.set(s.allowParkourPlace, false);
            lease.set(s.allowInventory, false);
            lease.set(s.autoTool, false);
            lease.set(s.allowWaterBucketFall, false);
            lease.set(s.enterPortal, false);
            lease.set(s.rightClickContainerOnArrival, false);
            lease.set(s.disconnectOnArrival, false);
            return lease;
        }
    }

    private <T> void set(Settings.Setting<T> setting, T forced) {
        changes.add(new Change<>(setting, setting.value, forced));
        setting.value = forced;
    }

    boolean intact() {
        synchronized (SettingsUtil.class) {
            return active == this && changes.stream().allMatch(Change::intact);
        }
    }

    public static boolean deferSave(Settings settings) {
        synchronized (SettingsUtil.class) {
            if (active == null || active.settings != settings) return false;
            active.saveRequested = true;
            return true;
        }
    }

    @Override public void close() {
        synchronized (SettingsUtil.class) {
            if (active != this) return;
            for (var change : changes.reversed()) change.restore();
            active = null;
            if (saveRequested) SettingsUtil.save(settings);
        }
    }

    private record Change<T>(Settings.Setting<T> setting, T previous, T forced) {
        boolean intact() { return setting.value == forced; }

        void restore() {
            if (intact()) setting.value = previous;
        }
    }
}
