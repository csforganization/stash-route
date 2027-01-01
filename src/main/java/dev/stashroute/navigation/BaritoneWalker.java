package dev.stashroute.navigation;

import dev.stashroute.compat.ClientUi;
import baritone.api.BaritoneAPI;
import baritone.api.IBaritone;
import baritone.api.pathing.goals.Goal;
import baritone.api.pathing.goals.GoalBlock;
import baritone.api.pathing.goals.GoalComposite;
import baritone.api.pathing.goals.GoalGetToBlock;
import baritone.api.pathing.goals.GoalXZ;
import baritone.api.process.ICustomGoalProcess;
import baritone.api.utils.input.Input;
import dev.stashroute.storage.ContainerKey;
import dev.stashroute.transfer.TransferController;
import dev.stashroute.transfer.TransferController.WalkResult;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;

/** Supplies destinations to Baritone; only Baritone finds paths, and only the transfer controller opens menus. */
public final class BaritoneWalker implements TransferController.Walker {
    private static final int MAX_INTERACTION_LEGS = 3;
    private static final int MAX_LANDING_TICKS = 20;

    private enum Leg { UNLOADED, NATIVE, INTERACTION, PICKUP }

    private Route route;
    private Attempt attempt;

    @Override public boolean readyToInteract(Minecraft client, ContainerKey target) {
        if (manualMovement(client)) return false;
        Route r = route;
        if (r != null) {
            if (!r.matches(client, target) || r.takenOver() || !r.settings.intact()) return false;
            r.stop();
            if (r.inFlight()) return false;
        }
        return client.player != null && client.player.onGround();
    }

    @Override public WalkResult tick(Minecraft client, ContainerKey target, boolean verified) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null || ClientUi.screen(client) != null || !client.isWindowActive()
                || manualMovement(client)) return WalkResult.INTERRUPTED;
        Route r = route;
        if (r != null) {
            if (r.takenOver() || !r.settings.intact()) return WalkResult.INTERRUPTED;
            if (!r.matches(client, target) && !r.stopping) return WalkResult.INTERRUPTED;
            if (r.stopping || (r.leg == Leg.UNLOADED) == verified) {
                r.stop();
                if (r.inFlight()) return WalkResult.MOVING;
                cleanup(client);
            } else if (r.process.getGoal() == r.goal || r.inFlight()) {
                return WalkResult.MOVING;
            } else if (r.leg == Leg.UNLOADED) {
                return WalkResult.UNREACHABLE;
            } else {
                // Native adjacency (or a previous interaction cell) ended without a live valid ray.
                r.stop();
                cleanup(client);
            }
        }

        IBaritone baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (busy(baritone)) return WalkResult.INTERRUPTED;
        var process = baritone.getCustomGoalProcess();
        Goal goal;
        Leg leg;
        if (verified) {
            if (attempt == null || !attempt.matches(client, target)) attempt = new Attempt(target, player, client.level);
            Goal nativeGoal = null;
            if (!attempt.nativeTried) {
                attempt.nativeTried = true;
                Goal first = new GoalGetToBlock(target.first());
                nativeGoal = target.second() == null ? first : new GoalComposite(first, new GoalGetToBlock(target.second()));
            }
            if (nativeGoal != null && !nativeGoal.isInGoal(player.blockPosition())) {
                goal = nativeGoal;
                leg = Leg.NATIVE;
            } else {
                if (!player.onGround()) {
                    return ++attempt.landingTicks <= MAX_LANDING_TICKS ? WalkResult.MOVING : WalkResult.UNREACHABLE;
                }
                attempt.landingTicks = 0;
                if (attempt.interactionLegs >= MAX_INTERACTION_LEGS) return WalkResult.UNREACHABLE;
                // An exact goal in our current block cell would finish immediately without repositioning.
                attempt.excluded.add(player.blockPosition());
                var feet = LoadedInteractionPositions.find(client.level, player, target, attempt.excluded);
                if (feet.isEmpty()) return WalkResult.UNREACHABLE;
                goal = feet.size() == 1 ? new GoalBlock(feet.getFirst())
                        : new GoalComposite(feet.stream().map(GoalBlock::new).toArray(Goal[]::new));
                attempt.excluded.addAll(feet);
                attempt.interactionLegs++;
                leg = Leg.INTERACTION;
            }
        } else {
            attempt = null;
            var pos = target.first();
            if (player.getBlockX() == pos.getX() && player.getBlockZ() == pos.getZ()) return WalkResult.UNREACHABLE;
            goal = null;
            leg = Leg.UNLOADED;
        }

        var lease = WalkingSettings.acquire(BaritoneAPI.getSettings());
        try {
            if (leg == Leg.UNLOADED) {
                var pos = target.first();
                if (!baritone.getCommandManager().execute("goto " + pos.getX() + " " + pos.getZ())) return WalkResult.UNREACHABLE;
                goal = process.getGoal();
                if (!(goal instanceof GoalXZ xz) || xz.getX() != pos.getX() || xz.getZ() != pos.getZ()) {
                    return WalkResult.UNREACHABLE;
                }
            } else {
                process.setGoalAndPath(goal);
            }
            route = new Route(baritone, process, target, player, client.level, goal, lease, leg);
            return WalkResult.MOVING;
        } finally {
            if (route == null) lease.close();
        }
    }

    /** Step to the cleared placement cell only when the confirmed drop rolled out of pickup range. */
    public boolean approachPickup(Minecraft client, BlockPos pos) {
        if (route != null || client.player == null || client.level == null || !client.player.onGround()
                || manualMovement(client) || !pos.closerThan(client.player.blockPosition(), 1.5)) return false;
        var baritone = BaritoneAPI.getProvider().getPrimaryBaritone();
        if (busy(baritone)) return false;
        var process = baritone.getCustomGoalProcess();
        var goal = new GoalBlock(pos);
        var lease = WalkingSettings.acquire(BaritoneAPI.getSettings());
        try {
            process.setGoalAndPath(goal);
            route = new Route(baritone, process, null, client.player, client.level, goal, lease, Leg.PICKUP);
            return true;
        } finally {
            if (route == null) lease.close();
        }
    }

    public boolean ownsPickup(Minecraft client) {
        return route != null && route.leg == Leg.PICKUP && !route.stopping && route.player == client.player
                && route.level == client.level && !route.takenOver() && route.settings.intact() && !manualMovement(client);
    }

    @Override public boolean awaitingStop() {
        return route != null && route.stopping && !route.takenOver();
    }

    @Override public void stop(Minecraft client) {
        attempt = null;
        if (route != null) route.stop();
        cleanup(client);
    }

    /** Native goto may right-click a door; StashRoute still tracks that packet for menu ordering. */
    public boolean usingRouteFacility(Minecraft client) {
        Route r = route;
        return r != null && !r.stopping && r.player == client.player && r.level == client.level
                && r.process.getGoal() == r.goal && !r.takenOver() && r.settings.intact()
                && !client.options.keyUse.isDown()
                && r.baritone.getInputOverrideHandler().isInputForcedDown(Input.CLICK_RIGHT);
    }

    public void cleanup(Minecraft client) {
        Route r = route;
        if (r == null || !r.stopping) return;
        if (r.inFlight() && !r.takenOver() && client.level == r.level) return;
        route = null;
        r.settings.close();
    }

    /** No further game tick is guaranteed during client shutdown. */
    public void shutdown() {
        Route r = route;
        route = null;
        attempt = null;
        if (r == null) return;
        try {
            r.stop();
        } finally {
            r.settings.close();
        }
    }

    private static boolean manualMovement(Minecraft client) {
        var keys = client.options;
        return keys.keyUp.isDown() || keys.keyDown.isDown() || keys.keyLeft.isDown() || keys.keyRight.isDown()
                || keys.keyJump.isDown() || keys.keyShift.isDown() || keys.keySprint.isDown();
    }

    private static boolean busy(IBaritone b) {
        var path = b.getPathingBehavior();
        return path.hasPath() || path.getInProgress().isPresent()
                || Stream.of(b.getCustomGoalProcess(), b.getGetToBlockProcess(), b.getMineProcess(),
                    b.getBuilderProcess(), b.getFollowProcess(), b.getExploreProcess(), b.getFarmProcess(),
                    b.getElytraProcess()).anyMatch(p -> p.isActive());
    }

    private static final class Attempt {
        final ContainerKey target;
        final LocalPlayer player;
        final ClientLevel level;
        final Set<BlockPos> excluded = new HashSet<>();
        boolean nativeTried;
        int interactionLegs;
        int landingTicks;

        Attempt(ContainerKey target, LocalPlayer player, ClientLevel level) {
            this.target = target;
            this.player = player;
            this.level = level;
        }

        boolean matches(Minecraft client, ContainerKey key) {
            return target.equals(key) && client.player == player && client.level == level;
        }
    }

    private static final class Route {
        final IBaritone baritone;
        final ICustomGoalProcess process;
        final ContainerKey target;
        final LocalPlayer player;
        final ClientLevel level;
        final Goal goal;
        final WalkingSettings settings;
        final Leg leg;
        boolean stopping;

        Route(IBaritone baritone, ICustomGoalProcess process, ContainerKey target, LocalPlayer player,
              ClientLevel level, Goal goal, WalkingSettings settings, Leg leg) {
            this.baritone = baritone;
            this.process = process;
            this.target = target;
            this.player = player;
            this.level = level;
            this.goal = goal;
            this.settings = settings;
            this.leg = leg;
        }

        boolean matches(Minecraft client, ContainerKey key) {
            return leg != Leg.PICKUP && target.equals(key) && client.player == player && client.level == level;
        }

        boolean takenOver() {
            if (process.getGoal() != null && process.getGoal() != goal) return true;
            return baritone.getPathingControlManager().mostRecentInControl()
                    .filter(owner -> owner != process && !owner.isTemporary()).isPresent();
        }

        boolean inFlight() {
            var path = baritone.getPathingBehavior();
            return (path.getCurrent() != null && path.getCurrent().getPath().getGoal() == goal)
                    || path.getInProgress().filter(finder -> finder.getGoal() == goal).isPresent();
        }

        void stop() {
            if (stopping) return;
            stopping = true;
            // Do not issue global #stop: it could also cancel a user-owned task.
            if (process.getGoal() == goal) process.onLostControl();
        }
    }
}
