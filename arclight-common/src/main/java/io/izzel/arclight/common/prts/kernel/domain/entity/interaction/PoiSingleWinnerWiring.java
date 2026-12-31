/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;
import io.izzel.arclight.common.prts.kernel.domain.entity.OwnerSite;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The real point-of-interest record is the only ticket authority. This wiring surrounds the
 * manager's own candidate calls so the actual native mutator runs exactly once under a short-lived
 * occupancy credential; it never edits capacity itself and it keeps no cross-tick ticket. The
 * credential names the record by world incarnation and block position and is retained (isolated)
 * when the native callback fails, so an unknown effect is never reported as a clean release.
 */
public final class PoiSingleWinnerWiring {

    private enum TakeOutcome {
        GRANTED,
        CAPACITY_FALSE
    }

    private enum CallKind {
        TAKE,
        RELEASE
    }

    private static final class TakeFrame {

        private final long id;
        private TakeOutcome outcome;
        private PoiRecord candidate;

        private TakeFrame(long id) {
            this.id = id;
        }
    }

    /** One manager call on this thread: the actual world identity and, once the native candidate
     * call site binds it, the exact record the manager used. A manager context alone never proves
     * that a record belongs to the manager. The closed supplier is consulted again before and after
     * each mutation, so a manager that closes in between cannot leave a clean-looking ownership. */
    private static final class ManagerCall {

        private final long id;
        private final CallKind kind;
        private final Object managerRef;
        private final ServerLevel actualLevel;
        private final String worldId;
        private final long worldIncarnation;
        private final long expectedPos;
        private final BooleanSupplier identityValid;
        private PoiRecord candidate;

        private ManagerCall(long id, CallKind kind, Object managerRef, ServerLevel actualLevel,
                            String worldId, long worldIncarnation, long expectedPos,
                            BooleanSupplier identityValid) {
            this.id = id;
            this.kind = kind;
            this.managerRef = managerRef;
            this.actualLevel = actualLevel;
            this.worldId = worldId;
            this.worldIncarnation = worldIncarnation;
            this.expectedPos = expectedPos;
            this.identityValid = identityValid;
        }

        private boolean identityValidNow() {
            return identityValid != null && identityValid.getAsBoolean();
        }
    }

    /** One short-lived occupancy credential. A nested same-resource call borrows the parent instead
     * of minting a competing epoch, but only when the manager call, the exact record, the domain,
     * the authority and the installed generation all match; otherwise the record is asked for
     * again and a conflict is refused. */
    private static final class Credential {

        private final PoiAuthority authority;
        private final OwnerToken token;
        private final OwnershipDomain domain;
        private final Object managerRef;
        private final PoiRecord record;
        private final long generation;
        private int depth;
        private boolean isolated;

        private Credential(PoiAuthority authority, OwnerToken token, OwnershipDomain domain,
                           Object managerRef, PoiRecord record, long generation) {
            this.authority = authority;
            this.token = token;
            this.domain = domain;
            this.managerRef = managerRef;
            this.record = record;
            this.generation = generation;
            this.depth = 1;
        }
    }

    /** The canonical registry and owner site a mutation runs under. Production derives it from the
     * kernel owner context; tests pass the same shape over a real registry. */
    public record PoiAuthority(OwnerRegistry registry, String siteId, HolderKind holderKind) {
    }

    /** The previous candidate a binding replaced. The manager call site restores it in a finally so
     * a nested raw binding cannot leave an unrelated record as the outer take candidate. */
    public static final class Binding {

        private final ManagerCall call;
        private final PoiRecord previousCall;
        private final TakeFrame frame;
        private final PoiRecord previousFrame;

        private Binding(ManagerCall call, PoiRecord previousCall, TakeFrame frame,
                        PoiRecord previousFrame) {
            this.call = call;
            this.previousCall = previousCall;
            this.frame = frame;
            this.previousFrame = previousFrame;
        }
    }

    private static final ThreadLocal<Deque<TakeFrame>> TAKE_STACK =
        ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<Deque<ManagerCall>> MANAGER_CALLS =
        ThreadLocal.withInitial(ArrayDeque::new);
    private static final ThreadLocal<Deque<Credential>> CREDENTIALS =
        ThreadLocal.withInitial(ArrayDeque::new);
    private static final AtomicLong TAKE_IDS = new AtomicLong();
    private static final AtomicLong CALL_IDS = new AtomicLong();

    private static PoiClaimStore store = new PoiClaimStore();

    private PoiSingleWinnerWiring() {
    }

    public static boolean enabled() {
        return EntityTickOwnership.poiEnabled();
    }

    private static final int POI_BACKOFF_BASE_TICKS = 40;
    private static final int POI_BACKOFF_MAX_TICKS = 160;
    private static final int POI_PASSENGER_BACKOFF_MAX_TICKS = 80;
    private static final int POI_BACKOFF_MAX_ENTRIES = 8192;
    public static final int PASSENGER_POI_SCAN_RADIUS = 4;

    private record PoiPathBackoff(long nextAllowedTick, int originX, int originY, int originZ, int streak) {
    }

    private record BehaviorPoiBackoff(long nextAllowedTick, int originX, int originY, int originZ,
                                      boolean wasPassenger, int streak) {
    }

    private static final class BehaviorAttemptFrame {
        boolean active;
        int mobId;
        int behaviorId;
        long gameTime;
        BlockPos origin;
        boolean passenger;
        BehaviorAttemptFrame parent;
    }

    private static final ConcurrentHashMap<Long, PoiPathBackoff> POI_PATH_BACKOFF =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, BehaviorPoiBackoff> BEHAVIOR_POI_BACKOFF =
        new ConcurrentHashMap<>();
    private static final ThreadLocal<BehaviorAttemptFrame> BEHAVIOR_ATTEMPT =
        ThreadLocal.withInitial(BehaviorAttemptFrame::new);

    /** Stable per-behavior identity distinguishing JOB_SITE, HOME, and MEETING_POINT AcquirePoi instances. */
    public static int behaviorIdentity(Object acquirablePoi, Object memory) {
        int id = System.identityHashCode(acquirablePoi) ^ Integer.rotateLeft(System.identityHashCode(memory), 13);
        return id == 0 ? 1 : id;
    }

    /** Returns remaining cooldown ticks (>0) when this (mob, AcquirePoi behavior) is inside backoff
     * within its movement radius and passenger state has not changed; 0 otherwise. */
    public static long behaviorBackoffRemainingTicks(int mobId, int behaviorId, long nowTick,
                                                     BlockPos origin, boolean isPassenger) {
        if (origin == null || behaviorId == 0) {
            return 0L;
        }
        long key = poiBackoffKey(mobId, behaviorId);
        BehaviorPoiBackoff state = BEHAVIOR_POI_BACKOFF.get(key);
        if (state == null) {
            return 0L;
        }
        if (nowTick >= state.nextAllowedTick) {
            return 0L;
        }
        if (state.wasPassenger != isPassenger) {
            BEHAVIOR_POI_BACKOFF.remove(key, state);
            return 0L;
        }
        int dx = origin.getX() - state.originX;
        int dy = origin.getY() - state.originY;
        int dz = origin.getZ() - state.originZ;
        int maxDistSq = isPassenger ? 4 : 16;
        if (dx * dx + dy * dy + dz * dz > maxDistSq) {
            BEHAVIOR_POI_BACKOFF.remove(key, state);
            return 0L;
        }
        return state.nextAllowedTick - nowTick;
    }

    /** Updates per-(mob, AcquirePoi behavior) exponential backoff (40->80->160t walking, 40->80t passenger). */
    public static void recordBehaviorPoiOutcome(int mobId, int behaviorId, long nowTick,
                                                BlockPos origin, boolean isPassenger, boolean succeeded) {
        if (origin == null || behaviorId == 0) {
            return;
        }
        long key = poiBackoffKey(mobId, behaviorId);
        if (succeeded) {
            BEHAVIOR_POI_BACKOFF.remove(key);
            return;
        }
        BehaviorPoiBackoff prev = BEHAVIOR_POI_BACKOFF.get(key);
        if (prev != null && nowTick < prev.nextAllowedTick && prev.wasPassenger == isPassenger) {
            return;
        }
        int nextStreak = (prev != null && prev.wasPassenger == isPassenger) ? Math.min(3, prev.streak + 1) : 1;
        int maxCooldown = isPassenger ? POI_PASSENGER_BACKOFF_MAX_TICKS : POI_BACKOFF_MAX_TICKS;
        int cooldown = Math.min(maxCooldown, POI_BACKOFF_BASE_TICKS << (nextStreak - 1));
        BEHAVIOR_POI_BACKOFF.put(key, new BehaviorPoiBackoff(
            nowTick + cooldown, origin.getX(), origin.getY(), origin.getZ(), isPassenger, nextStreak));
        if (BEHAVIOR_POI_BACKOFF.size() > POI_BACKOFF_MAX_ENTRIES) {
            BEHAVIOR_POI_BACKOFF.entrySet().removeIf(e -> e.getValue().nextAllowedTick <= nowTick);
            if (BEHAVIOR_POI_BACKOFF.size() > POI_BACKOFF_MAX_ENTRIES) {
                BEHAVIOR_POI_BACKOFF.clear();
            }
        }
    }

    /** Records the active AcquirePoi scan attempt on this thread without per-call allocation
     * on non-nested calls while preserving outer state if a mod hook re-enters synchronously. */
    public static void beginBehaviorAttempt(int mobId, int behaviorId, long gameTime,
                                            BlockPos origin, boolean passenger) {
        BehaviorAttemptFrame frame = BEHAVIOR_ATTEMPT.get();
        if (frame.active) {
            BehaviorAttemptFrame nested = new BehaviorAttemptFrame();
            nested.parent = frame;
            BEHAVIOR_ATTEMPT.set(nested);
            frame = nested;
        }
        frame.active = true;
        frame.mobId = mobId;
        frame.behaviorId = behaviorId;
        frame.gameTime = gameTime;
        frame.origin = origin;
        frame.passenger = passenger;
    }

    /** Returns true when an AcquirePoi.lambda$create$6 attempt is currently active on this thread. */
    public static boolean isBehaviorAttemptActive() {
        return BEHAVIOR_ATTEMPT.get().active;
    }

    /** Returns true when the active AcquirePoi attempt belongs to a passenger mob. */
    public static boolean isCurrentBehaviorAttemptPassenger() {
        BehaviorAttemptFrame frame = BEHAVIOR_ATTEMPT.get();
        return frame.active && frame.passenger;
    }

    /** Records the pathfinding outcome for the active AcquirePoi attempt on this thread. */
    public static void recordCurrentBehaviorAttemptOutcome(boolean succeeded) {
        BehaviorAttemptFrame frame = BEHAVIOR_ATTEMPT.get();
        if (!frame.active) {
            return;
        }
        recordBehaviorPoiOutcome(frame.mobId, frame.behaviorId, frame.gameTime,
            frame.origin, frame.passenger, succeeded);
    }

    /** Clears the active AcquirePoi attempt frame at lambda exit, restoring any outer nested frame. */
    public static void endBehaviorAttempt() {
        BehaviorAttemptFrame frame = BEHAVIOR_ATTEMPT.get();
        if (frame.parent != null) {
            BEHAVIOR_ATTEMPT.set(frame.parent);
            return;
        }
        frame.active = false;
        frame.origin = null;
    }

    /** Whether a candidate POI lies within immediate reach of a stationary passenger mob. */
    public static boolean isNearPassengerPoi(BlockPos mobPos, BlockPos poiPos, int validRange) {
        if (mobPos == null || poiPos == null) {
            return false;
        }
        double reach = Math.max(1, validRange) + 1.5d;
        return poiPos.distSqr(mobPos) <= reach * reach;
    }

    /** Order-independent signature of candidate POI coordinates for per-mob failure backoff. */
    public static int poiCandidateSignature(Set<com.mojang.datafixers.util.Pair<net.minecraft.core.Holder<net.minecraft.world.entity.ai.village.poi.PoiType>, BlockPos>> pois) {
        if (pois == null || pois.isEmpty()) {
            return 0;
        }
        int sum = 0;
        int xor = 0;
        int count = 0;
        for (var pair : pois) {
            BlockPos pos = pair != null ? pair.getSecond() : null;
            if (pos != null) {
                int h = Long.hashCode(pos.asLong());
                sum += h;
                xor ^= Integer.rotateLeft(h, 13);
                count++;
            }
        }
        return (sum * 31) ^ xor ^ (count * 0x9E3779B9);
    }

    private static long poiBackoffKey(int mobId, int poiSig) {
        return (((long) mobId) << 32) | (poiSig & 0xFFFFFFFFL);
    }

    /** Returns true when a mob recently failed to pathfind to the same POI candidate set from
     * within 4 blocks and is still inside its exponential backoff window (40 -> 80 -> 160 ticks). */
    public static boolean shouldSkipPoiPathSearch(int mobId, long nowTick, BlockPos origin, int poiSig) {
        if (origin == null || poiSig == 0) {
            return false;
        }
        long key = poiBackoffKey(mobId, poiSig);
        PoiPathBackoff state = POI_PATH_BACKOFF.get(key);
        if (state == null) {
            return false;
        }
        if (nowTick >= state.nextAllowedTick) {
            return false;
        }
        int dx = origin.getX() - state.originX;
        int dy = origin.getY() - state.originY;
        int dz = origin.getZ() - state.originZ;
        if (dx * dx + dy * dy + dz * dz > 16) {
            POI_PATH_BACKOFF.remove(key, state);
            return false;
        }
        return true;
    }

    /** Updates per-mob POI pathfinding backoff after AcquirePoi.findPathToPois completes. */
    public static void recordPoiPathOutcome(int mobId, long nowTick, BlockPos origin,
                                            int poiSig, boolean reachable) {
        if (origin == null || poiSig == 0) {
            return;
        }
        long key = poiBackoffKey(mobId, poiSig);
        if (reachable) {
            POI_PATH_BACKOFF.remove(key);
            return;
        }
        PoiPathBackoff prev = POI_PATH_BACKOFF.get(key);
        if (prev != null && nowTick < prev.nextAllowedTick) {
            return;
        }
        int nextStreak = prev != null ? Math.min(3, prev.streak + 1) : 1;
        int cooldown = Math.min(POI_BACKOFF_MAX_TICKS, POI_BACKOFF_BASE_TICKS << (nextStreak - 1));
        POI_PATH_BACKOFF.put(key, new PoiPathBackoff(
            nowTick + cooldown, origin.getX(), origin.getY(), origin.getZ(), nextStreak));
        if (POI_PATH_BACKOFF.size() > POI_BACKOFF_MAX_ENTRIES) {
            POI_PATH_BACKOFF.entrySet().removeIf(e -> e.getValue().nextAllowedTick <= nowTick);
            if (POI_PATH_BACKOFF.size() > POI_BACKOFF_MAX_ENTRIES) {
                POI_PATH_BACKOFF.clear();
            }
        }
    }

    /** Clears POI pathfinding backoff state (intended for tests and world resets). */
    public static void resetPoiPathBackoffForTests() {
        POI_PATH_BACKOFF.clear();
        BEHAVIOR_POI_BACKOFF.clear();
        endBehaviorAttempt();
    }

    /** Whether the native ticket bridge is on; off keeps the original take and mutators untouched. */
    public static boolean capacityBridgeEnabled() {
        return EntityTickOwnership.poiEnabled();
    }

    /** The canonical registry and site every production mutation runs under. */
    public static PoiAuthority productionAuthority() {
        KernelModule module = KernelModule.instance();
        if (module == null) {
            throw new IllegalStateException("the point-of-interest authority is unavailable");
        }
        OwnerSite site = module.ownerContext().primarySite();
        return new PoiAuthority(module.ownerContext().registry(), site.siteId(), site.holderKind());
    }

    /** Opens one take frame; a nested take pushes its own frame and keeps the outer one intact. */
    public static long beginTake() {
        long id = TAKE_IDS.incrementAndGet();
        TAKE_STACK.get().push(new TakeFrame(id));
        return id;
    }

    /** The manager's result, corrected only when this take's real acquire had no free ticket. */
    public static Optional<BlockPos> finishTake(long handle, Optional<BlockPos> result) {
        TakeFrame frame = TAKE_STACK.get().peek();
        if (frame == null || frame.id != handle || frame.outcome != TakeOutcome.CAPACITY_FALSE) {
            return result;
        }
        return Optional.empty();
    }

    /** Closes the take frame by its own handle; a mismatched close leaves the outer frame intact. */
    public static void endTake(long handle) {
        Deque<TakeFrame> stack = TAKE_STACK.get();
        TakeFrame frame = stack.peek();
        if (frame != null && frame.id == handle) {
            stack.pop();
            if (stack.isEmpty()) {
                TAKE_STACK.remove();
            }
        }
    }

    /**
     * Legacy direct entry: runs the original acquire once and reports its real boolean to the open
     * take frame. Production goes through {@link #acquireRecord} so the mutation is owned; this
     * stays for the frame-only tests and reports no ownership by itself.
     */
    public static boolean acquireTicket(BooleanSupplier nativeAcquire) {
        if (!capacityBridgeEnabled()) {
            return nativeAcquire.getAsBoolean();
        }
        boolean acquired = nativeAcquire.getAsBoolean();
        noteAcquire(acquired);
        return acquired;
    }

    private static void noteAcquire(boolean acquired) {
        TakeFrame frame = TAKE_STACK.get().peek();
        if (frame != null) {
            frame.outcome = acquired ? TakeOutcome.GRANTED : TakeOutcome.CAPACITY_FALSE;
        }
    }

    /** Opens a manager take scope from the actual manager, its level and a live identity check. */
    public static long beginManagerTake(Object managerRef, ServerLevel actualLevel,
                                        BooleanSupplier identityValid) {
        if (!enabled()) {
            return 0L;
        }
        return pushManagerCall(CallKind.TAKE, managerRef, actualLevel, -1L, identityValid);
    }

    /** Opens a manager release scope; the section binds the record at its own call site. */
    public static long beginManagerRelease(Object managerRef, ServerLevel actualLevel, long pos,
                                           BooleanSupplier identityValid) {
        if (!enabled()) {
            return 0L;
        }
        return pushManagerCall(CallKind.RELEASE, managerRef, actualLevel, pos, identityValid);
    }

    /** Package fixture: explicit manager identity values without claiming a production level. */
    static long beginManagerTakeForTests(Object managerRef, String worldId, long worldIncarnation,
                                         BooleanSupplier identityValid) {
        if (!enabled()) {
            return 0L;
        }
        return pushManagerCall(new ManagerCall(CALL_IDS.incrementAndGet(), CallKind.TAKE,
            managerRef, null, worldId, worldIncarnation, -1L, identityValid));
    }

    /** Package fixture: explicit manager identity values without claiming a production level. */
    static long beginManagerReleaseForTests(Object managerRef, String worldId,
                                            long worldIncarnation, long pos,
                                            BooleanSupplier identityValid) {
        if (!enabled()) {
            return 0L;
        }
        return pushManagerCall(new ManagerCall(CALL_IDS.incrementAndGet(), CallKind.RELEASE,
            managerRef, null, worldId, worldIncarnation, pos, identityValid));
    }

    private static long pushManagerCall(CallKind kind, Object managerRef, ServerLevel actualLevel,
                                        long expectedPos, BooleanSupplier identityValid) {
        String worldId = null;
        long incarnation = 0L;
        if (actualLevel != null) {
            worldId = EntityTickOwnership.worldIdOfLevel(actualLevel);
            incarnation = EntityTickOwnership.worldIncarnationOfLevel(actualLevel);
        }
        return pushManagerCall(new ManagerCall(CALL_IDS.incrementAndGet(), kind, managerRef,
            actualLevel, worldId, incarnation, expectedPos, identityValid));
    }

    private static long pushManagerCall(ManagerCall call) {
        MANAGER_CALLS.get().push(call);
        return call.id;
    }

    /** Binds the exact record the manager's take candidate call is about to mutate and returns the
     * previous binding, which the caller restores after the native call unwinds. */
    public static Binding bindTakeCandidate(PoiRecord record) {
        if (!enabled() || record == null) {
            return null;
        }
        ManagerCall call = MANAGER_CALLS.get().peek();
        PoiRecord previousCall = null;
        if (call != null && call.kind == CallKind.TAKE) {
            previousCall = call.candidate;
            call.candidate = record;
            bindAccess(record, call);
        }
        TakeFrame frame = TAKE_STACK.get().peek();
        PoiRecord previousFrame = null;
        if (frame != null) {
            previousFrame = frame.candidate;
            frame.candidate = record;
        }
        return new Binding(call, previousCall, frame, previousFrame);
    }

    /** Binds the exact record the section's release call resolved for this manager release. */
    public static Binding bindReleaseCandidate(PoiRecord record) {
        if (!enabled() || record == null) {
            return null;
        }
        ManagerCall call = MANAGER_CALLS.get().peek();
        if (call != null && call.kind == CallKind.RELEASE) {
            PoiRecord previous = call.candidate;
            call.candidate = record;
            bindAccess(record, call);
            return new Binding(call, previous, null, null);
        }
        return null;
    }

    /** Binds the record at the manager/section access point; a bind failure is left for the
     * mutation path to deny before any effect. */
    private static void bindAccess(PoiRecord record, ManagerCall call) {
        if (call == null || call.worldId == null) {
            return;
        }
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence != null) {
            occurrence.bind(call.worldId, call.worldIncarnation);
        }
    }

    /** Restores the candidate a binding replaced; a null binding restores nothing. */
    public static void restoreCandidate(Binding binding) {
        if (binding == null) {
            return;
        }
        if (binding.call != null) {
            binding.call.candidate = binding.previousCall;
        }
        if (binding.frame != null) {
            binding.frame.candidate = binding.previousFrame;
        }
    }

    /** Closes the manager call whose handle the caller received from its begin. */
    public static void endManagerCall(long handle) {
        if (handle == 0L) {
            return;
        }
        Deque<ManagerCall> calls = MANAGER_CALLS.get();
        ManagerCall call = calls.peek();
        if (call != null && call.id == handle) {
            calls.pop();
            if (calls.isEmpty()) {
                MANAGER_CALLS.remove();
            }
        }
    }

    /**
     * Runs the real acquire mutator exactly once under the canonical occupancy credential of the
     * record the manager's candidate call bound. The owner's world and incarnation must match the
     * manager's actual identity; a raw owner record without a manager call is denied before any
     * effect, while a plain host raw record stays explicitly uncovered. Off runs the original path.
     */
    public static boolean acquireRecord(PoiAuthority authority, PoiRecord record,
                                        BooleanSupplier nativeAcquire) {
        if (!enabled()) {
            return nativeAcquire.getAsBoolean();
        }
        ManagerCall call = MANAGER_CALLS.get().peek();
        if (call != null) {
            validateManagerIdentity(call, authority.registry(), "before the acquire");
            if (call.kind != CallKind.TAKE) {
                throw deny("a record acquire outside the manager take");
            }
            if (call.candidate != record) {
                throw deny("the record is not the manager's take candidate");
            }
            if (call.worldId == null) {
                if (EntityTickOwnership.poiContext() != null) {
                    throw deny("an owner mutation without an actual manager world");
                }
                return nativeAcquire.getAsBoolean();
            }
            PoiRecordOccurrence occurrence = bindOccurrence(record, call);
            validateActorWorld(call.worldId, call.worldIncarnation);
            return runMutation(authority, record, call.worldId, call.worldIncarnation,
                occurrence, call, true, nativeAcquire);
        }
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence != null && occurrence.bound()) {
            PoiRecordOccurrence.Snapshot snapshot = occurrence.snapshot();
            if (snapshot.retired()) {
                throw deny("the record is retired");
            }
            String worldId = snapshot.worldId();
            long incarnation = snapshot.incarnation();
            validateBoundIdentity(worldId, incarnation, authority.registry(), "before the acquire");
            validateActorWorld(worldId, incarnation);
            return runMutation(authority, record, worldId, incarnation, occurrence, null, true,
                nativeAcquire);
        }
        if (EntityTickOwnership.poiContext() != null) {
            throw deny("an owner record mutation without a bound identity");
        }
        return nativeAcquire.getAsBoolean();
    }

    /**
     * Runs the real release mutator exactly once under the same credential protocol. The section
     * binds the exact record it looked up, so a raw other record can neither borrow the world nor
     * release another record's ticket.
     */
    public static boolean releaseRecord(PoiAuthority authority, PoiRecord record,
                                        BooleanSupplier nativeRelease) {
        if (!enabled()) {
            return nativeRelease.getAsBoolean();
        }
        ManagerCall call = MANAGER_CALLS.get().peek();
        if (call != null) {
            validateManagerIdentity(call, authority.registry(), "before the release");
            if (call.kind != CallKind.RELEASE) {
                throw deny("a record release outside the manager release");
            }
            if (call.candidate != record) {
                throw deny("the record is not the manager's release candidate");
            }
            if (call.expectedPos != record.getPos().asLong()) {
                throw deny("the record position differs from the manager release");
            }
            if (call.worldId == null) {
                if (EntityTickOwnership.poiContext() != null) {
                    throw deny("an owner release without an actual manager world");
                }
                return nativeRelease.getAsBoolean();
            }
            PoiRecordOccurrence occurrence = bindOccurrence(record, call);
            validateActorWorld(call.worldId, call.worldIncarnation);
            return runMutation(authority, record, call.worldId, call.worldIncarnation,
                occurrence, call, false, nativeRelease);
        }
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence != null && occurrence.bound()) {
            PoiRecordOccurrence.Snapshot snapshot = occurrence.snapshot();
            if (snapshot.retired()) {
                throw deny("the record is retired");
            }
            String worldId = snapshot.worldId();
            long incarnation = snapshot.incarnation();
            validateBoundIdentity(worldId, incarnation, authority.registry(), "before the release");
            validateActorWorld(worldId, incarnation);
            return runMutation(authority, record, worldId, incarnation, occurrence, null, false,
                nativeRelease);
        }
        if (EntityTickOwnership.poiContext() != null) {
            throw deny("an owner record release without a bound identity");
        }
        return nativeRelease.getAsBoolean();
    }

    /** Binds the exact record to the manager's actual identity. A manager path never degrades: a
     * missing record identity, a retired record, a different installed identity or an unbindable
     * identity (empty world, non-positive incarnation, exhausted generation) is an illegal state
     * before any effect. Only the no-manager raw host path below may stay legacy and uncovered. */
    private static PoiRecordOccurrence bindOccurrence(PoiRecord record, ManagerCall call) {
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence == null) {
            throw deny("the record has no lifecycle identity");
        }
        if (occurrence.retired()) {
            throw deny("the record is retired");
        }
        if (occurrence.bound()) {
            if (!occurrence.bind(call.worldId, call.worldIncarnation)) {
                throw deny("the record is already bound to another world");
            }
            return occurrence;
        }
        if (!occurrence.bind(call.worldId, call.worldIncarnation)) {
            throw deny("the manager identity is not a real record occurrence");
        }
        return occurrence;
    }

    private static PoiRecordOccurrence occurrence(PoiRecord record) {
        return record instanceof PoiRecordIdentity identity ? identity.bridge$occurrence() : null;
    }

    private static void validateBoundIdentity(String worldId, long incarnation,
                                              OwnerRegistry registry, String phase) {
        if (worldId == null) {
            throw deny("the record has no bound world " + phase);
        }
        if (incarnation > 0L) {
            long live = registry.worldEpochOf(worldId);
            if (live != incarnation) {
                throw deny((live == 0L ? "the registry lost the world incarnation"
                    : "the registry world incarnation changed") + " " + phase);
            }
        }
    }

    private static boolean runMutation(PoiAuthority authority, PoiRecord record, String worldId,
                                       long incarnation, PoiRecordOccurrence occurrence,
                                       ManagerCall call, boolean take,
                                       BooleanSupplier nativeCall) {
        Credential credential = beginCredential(authority, worldId, incarnation, record, occurrence,
            call);
        long generation = occurrence == null ? 0L : occurrence.snapshot().generation();
        ServerThreadOwnerPhase.PoiCapacityBridge.Reservation reservation =
            ServerThreadOwnerPhase.PoiCapacityBridge.preReserve(worldId, incarnation,
                record.getPos().asLong(), generation);
        if (reservation == null) {
            // The owner body reserved no bounded capacity: release this right cleanly (no effect
            // ran) and refuse the mutation rather than silently dropping the reserve answer.
            IllegalStateException denied =
                deny("the owner body has no capacity for the point-of-interest mutation");
            try {
                endCredential(credential, null);
            } catch (RuntimeException releaseFailure) {
                denied.addSuppressed(releaseFailure);
            }
            throw denied;
        }
        int ticketsBefore = record.getFreeTickets();
        boolean result;
        try {
            result = nativeCall.getAsBoolean();
        } catch (RuntimeException | Error failure) {
            if (io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps.isControlledSignal(failure)
                && record.getFreeTickets() == ticketsBefore
                && (occurrence == null || (!occurrence.snapshot().retired()
                    && occurrence.snapshot().generation() == credential.generation))) {
                try {
                    endCredential(credential, null);
                } catch (RuntimeException releaseFailure) {
                    failure.addSuppressed(releaseFailure);
                }
                throw failure;
            }
            if (occurrence != null) {
                occurrence.markCapacityUnknown();
            }
            recordUnknown(reservation, record, failure);
            endCredential(credential, failure);
            throw failure;
        }
        if (occurrence != null) {
            PoiRecordOccurrence.Snapshot snapshot = occurrence.snapshot();
            if (snapshot.retired() || snapshot.generation() != credential.generation) {
                // The directory replaced the exact record while its native body ran: the old
                // reference must not publish a clean state, so keep the right isolated and surface
                // the refusal. It does not stop the directory change itself; that needs a later
                // section-level mutation control.
                occurrence.markCapacityUnknown();
                IllegalStateException denied = deny("the record was retired during the mutation");
                recordUnknown(reservation, record, denied);
                endCredential(credential, denied);
                throw denied;
            }
            occurrence.noteCapacityObserved(record.getFreeTickets());
        }
        try {
            if (call != null) {
                validateManagerIdentity(call, authority.registry(), "after the mutation");
            } else {
                validateBoundIdentity(worldId, incarnation, authority.registry(),
                    "after the mutation");
            }
        } catch (RuntimeException | Error failure) {
            // The mutation may already be applied but the identity is no longer the one the
            // credential names: retain the right instead of reporting a clean release.
            recordUnknown(reservation, record, failure);
            endCredential(credential, failure);
            throw failure;
        }
        boolean recorded;
        try {
            recorded = recordCapacity(reservation, record);
        } catch (RuntimeException prefixFailure) {
            endCredential(credential, prefixFailure);
            throw prefixFailure;
        }
        if (!recorded) {
            IllegalStateException denied = deny("the owner capacity prefix could not be recorded");
            endCredential(credential, denied);
            throw denied;
        }
        endCredential(credential, null);
        if (take) {
            noteAcquireFor(record, result);
        }
        return result;
    }

    /** Records the confirmed capacity on the owner's same-ticket handle; a no-op host handle is a
     * success, an absent prefix or a refused handle is a failure that must retain the right. */
    private static boolean recordCapacity(ServerThreadOwnerPhase.PoiCapacityBridge.Reservation
                                              reservation, PoiRecord record) {
        if (reservation.noop()) {
            return true;
        }
        Optional<PoiCapacityPrefix> prefix = capacityPrefix(record);
        if (prefix.isEmpty()) {
            return false;
        }
        PoiCapacityPrefix value = prefix.get();
        return ServerThreadOwnerPhase.PoiCapacityBridge.record(reservation, value.knownRevision(),
            value.lastFreeTickets(), value.capacityKnown());
    }

    /** Records an unknown capacity on the same ticket without ever replacing the original failure. */
    private static void recordUnknown(ServerThreadOwnerPhase.PoiCapacityBridge.Reservation
                                          reservation, PoiRecord record, Throwable original) {
        if (reservation.noop()) {
            return;
        }
        try {
            Optional<PoiCapacityPrefix> prefix = capacityPrefix(record);
            long revision = prefix.map(PoiCapacityPrefix::knownRevision).orElse(0L);
            int free = prefix.map(PoiCapacityPrefix::lastFreeTickets)
                .orElseGet(record::getFreeTickets);
            if (!ServerThreadOwnerPhase.PoiCapacityBridge.record(reservation, revision, free,
                false)) {
                original.addSuppressed(deny("the owner capacity prefix could not be recorded"));
            }
        } catch (RuntimeException prefixFailure) {
            original.addSuppressed(prefixFailure);
        }
    }

    private static Credential beginCredential(PoiAuthority authority, String worldId,
                                              long incarnation, PoiRecord record,
                                              PoiRecordOccurrence occurrence, ManagerCall call) {
        Object managerRef = call == null ? null : call.managerRef;
        long generation = occurrence == null ? 0L : occurrence.snapshot().generation();
        return beginCredential(authority, worldId, incarnation, record.getPos().asLong(), managerRef,
            record, generation);
    }

    private static Credential beginCredential(PoiAuthority authority, String worldId,
                                              long incarnation, long pos, Object managerRef,
                                              PoiRecord record, long generation) {
        OwnershipDomain domain = InteractionResources.poiOccupancy(worldId,
            "incarnation=" + incarnation + "|pos=" + pos);
        Deque<Credential> held = CREDENTIALS.get();
        for (Credential existing : held) {
            if (!existing.authority.equals(authority) || !existing.domain.equals(domain)) {
                continue;
            }
            if (existing.isolated) {
                throw deny("the record state is already unknown");
            }
            if (existing.managerRef == managerRef && existing.record == record
                && existing.generation == generation && installed(existing)) {
                existing.depth++;
                return existing;
            }
        }
        OwnerToken token = new OwnerToken(worldId, WriteLevel.OBJECT, domain.domainId(),
            authority.registry().mintEpoch(), WriteVersionSlots.NOT_CARRIED, 0L, 0L,
            authority.holderKind(), authority.siteId(), 0L, incarnation);
        if (!authority.registry().acquirePinned(token)) {
            throw deny("the record is occupied by another holder");
        }
        Credential credential = new Credential(authority, token, domain, managerRef, record,
            generation);
        held.push(credential);
        return credential;
    }

    /** Marks the exact record retired when the section directory replaces or removes it; a pending
     * right stays with the registry and is never cleared here. */
    public static void retireRecord(PoiRecord record) {
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence != null) {
            occurrence.retire();
        }
    }

    /** The record-owned capacity prefix an owner terminal can publish on the same ticket: the real
     * last observed capacity, its revision, and whether it is known. It is a pure snapshot read and
     * writes nothing. */
    public record PoiCapacityPrefix(String worldId, long worldIncarnation, long blockPos,
                                    long generation, long knownRevision, int lastFreeTickets,
                                    boolean capacityKnown) {
    }

    /** A pure snapshot of the record's own capacity state; empty when the record owns no bound
     * occurrence. No owner write face is touched. */
    public static Optional<PoiCapacityPrefix> capacityPrefix(PoiRecord record) {
        PoiRecordOccurrence occurrence = occurrence(record);
        if (occurrence == null) {
            return Optional.empty();
        }
        PoiRecordOccurrence.Snapshot snapshot = occurrence.snapshot();
        if (!snapshot.bound()) {
            return Optional.empty();
        }
        return Optional.of(new PoiCapacityPrefix(snapshot.worldId(), snapshot.incarnation(),
            record.getPos().asLong(), snapshot.generation(), snapshot.stateRevision(),
            snapshot.lastFreeTickets(), snapshot.capacityKnown()));
    }

    /** The opaque right one section directory change holds from before the map change to after it.
     * It keeps the exact binding and the initial snapshot, and closes the right only while that same
     * manager is still the live one. The legacy handle carries no credential. */
    public static final class DirectoryHold {

        static final DirectoryHold LEGACY = new DirectoryHold(null, null, null, null);

        private final PoiAuthority authority;
        private final PoiSectionBinding binding;
        private final PoiSectionBinding.Snapshot initial;
        private final Credential credential;

        private DirectoryHold(PoiAuthority authority, PoiSectionBinding binding,
                              PoiSectionBinding.Snapshot initial, Credential credential) {
            this.authority = authority;
            this.binding = binding;
            this.initial = initial;
            this.credential = credential;
        }

        /** The exact manager is still installed and live: same manager reference, same world and
         * incarnation, and the live validator still holds. Called outside the binding lock. */
        private boolean current() {
            PoiSectionBinding.Snapshot now = binding.snapshot();
            return now.managerRef() == initial.managerRef()
                && now.worldId() != null && now.worldId().equals(initial.worldId())
                && now.incarnation() == initial.incarnation()
                && now.identityValidNow();
        }
    }

    /** Opens the canonical position right of one directory change; an unbound section returns the
     * legacy handle for a plain host and denies an owner, and a closed/replaced manager is refused
     * before the effect. The exact initial snapshot is kept for the close-time recheck. */
    public static DirectoryHold beginDirectory(PoiSectionBinding binding, long pos) {
        if (!enabled()) {
            return DirectoryHold.LEGACY;
        }
        return beginDirectory(productionAuthority(), binding, pos);
    }

    static DirectoryHold beginDirectory(PoiAuthority authority, PoiSectionBinding binding, long pos) {
        if (!enabled()) {
            return DirectoryHold.LEGACY;
        }
        PoiSectionBinding.Snapshot snapshot = binding.snapshot();
        if (!snapshot.bound()) {
            if (EntityTickOwnership.poiContext() != null) {
                throw deny("an owner directory change without a bound section identity");
            }
            return DirectoryHold.LEGACY;
        }
        if (!snapshot.identityValidNow()) {
            throw deny("the section manager identity is closed or replaced before the change");
        }
        String worldId = snapshot.worldId();
        long incarnation = snapshot.incarnation();
        validateBoundIdentity(worldId, incarnation, authority.registry(),
            "before the directory change");
        return new DirectoryHold(authority, binding, snapshot,
            beginCredential(authority, worldId, incarnation, pos, binding, null, 0L));
    }

    /** Closes the directory right: a clean close rechecks the same live manager and the registry
     * epoch and releases; a closed/replaced manager or a throwable close retains it (unknown) and
     * never turns into a clean release. */
    public static void endDirectory(DirectoryHold hold, Throwable thrown) {
        if (hold == null || hold == DirectoryHold.LEGACY) {
            return;
        }
        if (thrown != null) {
            endCredential(hold.credential, thrown);
            return;
        }
        if (!hold.current()) {
            IllegalStateException denied =
                deny("the section manager identity is closed or replaced after the change");
            endCredential(hold.credential, denied);
            throw denied;
        }
        try {
            validateBoundIdentity(hold.initial.worldId(), hold.initial.incarnation(),
                hold.authority.registry(), "after the directory change");
        } catch (RuntimeException | Error failure) {
            endCredential(hold.credential, failure);
            throw failure;
        }
        endCredential(hold.credential, null);
    }

    /**
     * Runs one section directory change under the canonical world/incarnation/position right of the
     * section's own binding. An unbound section denies an owner before the effect and runs a plain
     * host legacy path; it never substitutes the actor's world. The binding's live manager validator
     * is rechecked before and after so a manager that closes while its world string still matches is
     * refused. A conflict faults before the change.
     */
    public static <T> T directoryMutation(PoiSectionBinding binding, long pos, Supplier<T> operation) {
        if (!enabled()) {
            return operation.get();
        }
        return directoryMutation(productionAuthority(), binding, pos, operation);
    }

    static <T> T directoryMutation(PoiAuthority authority, PoiSectionBinding binding, long pos,
                                   Supplier<T> operation) {
        if (!enabled()) {
            return operation.get();
        }
        DirectoryHold hold = beginDirectory(authority, binding, pos);
        T result;
        try {
            result = operation.get();
        } catch (RuntimeException | Error failure) {
            endDirectory(hold, failure);
            throw failure;
        }
        endDirectory(hold, null);
        return result;
    }

    /**
     * Clears a section under every affected position's canonical right, all or none in stable
     * position order: every right is taken before the single map change, the records are retired
     * only after that change returns, and a failure retains every taken right instead of clearing.
     * The snapshot set and the clear run in one synchronous section on the server thread with no
     * callback in between (the credential acquisition is non-blocking and runs no world code); a
     * true multi-writer directory would need a section-level mutation control, which this does not
     * claim. Every held right is settled even when one settlement fails, so the original failure is
     * preserved and no right is stranded.
     */
    public static void directoryClear(PoiSectionBinding binding, List<PoiRecord> records,
                                      Runnable operation) {
        if (!enabled()) {
            operation.run();
            return;
        }
        directoryClear(productionAuthority(), binding, records, operation);
    }

    static void directoryClear(PoiAuthority authority, PoiSectionBinding binding,
                               List<PoiRecord> records, Runnable operation) {
        if (!enabled()) {
            operation.run();
            return;
        }
        PoiSectionBinding.Snapshot snapshot = binding.snapshot();
        if (!snapshot.bound()) {
            if (EntityTickOwnership.poiContext() != null) {
                throw deny("an owner directory clear without a bound section identity");
            }
            operation.run();
            return;
        }
        if (!snapshot.identityValidNow()) {
            throw deny("the section manager identity is closed or replaced before the clear");
        }
        String worldId = snapshot.worldId();
        long incarnation = snapshot.incarnation();
        validateBoundIdentity(worldId, incarnation, authority.registry(),
            "before the directory clear");
        List<PoiRecord> ordered = new ArrayList<>(records);
        ordered.sort(Comparator.comparingLong(record -> record.getPos().asLong()));
        List<Credential> held = new ArrayList<>(ordered.size());
        try {
            for (PoiRecord record : ordered) {
                held.add(beginCredential(authority, worldId, incarnation,
                    record.getPos().asLong(), binding, null, 0L));
            }
        } catch (RuntimeException | Error failure) {
            RuntimeException cleanup = settle(held, null);
            if (cleanup != null) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        try {
            operation.run();
        } catch (RuntimeException | Error failure) {
            settle(held, failure);
            throw failure;
        }
        for (PoiRecord record : ordered) {
            retireRecord(record);
        }
        try {
            if (!binding.snapshot().identityValidNow()) {
                throw deny("the section manager identity is closed or replaced after the clear");
            }
            validateBoundIdentity(worldId, incarnation, authority.registry(),
                "after the directory clear");
        } catch (RuntimeException | Error failure) {
            settle(held, failure);
            throw failure;
        }
        RuntimeException cleanup = settle(held, null);
        if (cleanup != null) {
            throw cleanup;
        }
    }

    /** Settles every held credential even when one fails, so nothing is stranded; a supplied
     * original failure keeps its identity and receives the settlement failure as suppressed. */
    private static RuntimeException settle(List<Credential> held, Throwable original) {
        RuntimeException first = null;
        for (Credential credential : held) {
            try {
                endCredential(credential, original);
            } catch (RuntimeException failure) {
                if (first == null) {
                    first = failure;
                } else {
                    first.addSuppressed(failure);
                }
            }
        }
        if (original != null) {
            if (first != null) {
                original.addSuppressed(first);
            }
            return null;
        }
        return first;
    }

    private static boolean installed(Credential credential) {
        if (credential.authority.registry().isIsolated(credential.domain.worldId(),
            credential.domain.domainId())) {
            return false;
        }
        return credential.authority.registry()
            .lookup(credential.domain.worldId(), credential.domain.level(),
                credential.domain.domainId())
            .map(token -> token.equals(credential.token))
            .orElse(false);
    }

    private static void endCredential(Credential credential, Throwable thrown) {
        if (credential.depth > 1) {
            credential.depth--;
            if (thrown != null && !retain(credential)) {
                thrown.addSuppressed(deny("the record right could not be retained"));
            }
            return;
        }
        if (thrown != null) {
            // The native effect may already be applied and the callback failed: keep the right and
            // let the original failure surface instead of reporting a clean release. A retained
            // right lives in the registry; a failed retain keeps the thread credential poisoned.
            boolean retained = retain(credential);
            if (retained) {
                removeCredential(credential);
            } else {
                thrown.addSuppressed(deny("the record right could not be retained"));
            }
            return;
        }
        if (credential.isolated) {
            removeCredential(credential);
            throw deny("the record occupancy stays unknown after a failed callback");
        }
        boolean released = credential.authority.registry().release(credential.token);
        if (!released) {
            // A refused clean release is an unknown result, not a success: retain the right and
            // surface it. Only a successful retain moves the responsibility into the registry.
            if (retain(credential)) {
                removeCredential(credential);
            }
            throw deny("the record occupancy could not be released cleanly");
        }
        removeCredential(credential);
    }

    private static boolean retain(Credential credential) {
        credential.isolated = true;
        return credential.authority.registry().isolate(credential.token);
    }

    private static void validateManagerIdentity(ManagerCall call, OwnerRegistry registry,
                                                String phase) {
        // The live validator re-reads the actual manager: a closed or replaced owner fails here
        // even when the captured world string still matches.
        if (!call.identityValidNow()) {
            throw deny("the manager identity is closed or replaced " + phase);
        }
        if (call.actualLevel != null) {
            String liveWorld = EntityTickOwnership.worldIdOfLevel(call.actualLevel);
            long liveEpoch = EntityTickOwnership.worldIncarnationOfLevel(call.actualLevel);
            if (call.worldId != null && !call.worldId.equals(liveWorld)) {
                throw deny("the manager level now names another world " + phase);
            }
            if (call.worldIncarnation > 0L && call.worldIncarnation != liveEpoch) {
                throw deny("the manager guard epoch changed " + phase);
            }
        }
        if (call.worldId != null && call.worldIncarnation > 0L) {
            long live = registry.worldEpochOf(call.worldId);
            if (live != call.worldIncarnation) {
                throw deny((live == 0L ? "the registry lost the world incarnation"
                    : "the registry world incarnation changed") + " " + phase);
            }
        }
    }

    private static void removeCredential(Credential credential) {
        Deque<Credential> held = CREDENTIALS.get();
        held.remove(credential);
        if (held.isEmpty()) {
            CREDENTIALS.remove();
        }
    }

    private static void validateActorWorld(String worldId, long incarnation) {
        EntityTickOwnership.TypedUpdate context = EntityTickOwnership.poiContext();
        if (context == null) {
            return;
        }
        if (!worldId.equals(context.worldId())) {
            throw deny("the owner world differs from the manager world");
        }
        if (incarnation > 0L && context.worldIncarnation() > 0L
            && incarnation != context.worldIncarnation()) {
            throw deny("the owner incarnation differs from the manager incarnation");
        }
    }

    private static IllegalStateException deny(String reason) {
        return new IllegalStateException("point-of-interest mutation denied: " + reason);
    }

    private static void noteAcquireFor(PoiRecord record, boolean acquired) {
        TakeFrame frame = TAKE_STACK.get().peek();
        if (frame != null && frame.candidate == record) {
            frame.outcome = acquired ? TakeOutcome.GRANTED : TakeOutcome.CAPACITY_FALSE;
        }
    }

    static String recordKey(EntityTickOwnership.TypedUpdate update, BlockPos record) {
        return "world=" + update.worldId() + "|incarnation=" + update.worldIncarnation()
            + "|poi=" + record.asLong();
    }

    static String holder(EntityTickOwnership.TypedUpdate update) {
        return update.holdingBound() ? update.holdingId() : null;
    }

    /** Test-only reset of the singleton claim store; the store is owned by the server tick thread. */
    public static void resetForTests() {
        store = new PoiClaimStore();
    }

    /** Test-only view of the claim store; no production caller. */
    public static PoiClaimStore storeForTests() {
        return store;
    }

    /** Records a real take under the returned record; a failed take or an unbound entry records nothing. */
    public static void noteTakeResult(BlockPos searchCentre, Optional<BlockPos> record) {
        noteTakeResult(searchCentre, record, 1);
    }

    /** Records a real take only for a single-ticket record; a shared record keeps the real
     * capacity as its authority and is never forced into one holder. */
    public static void noteTakeResult(BlockPos searchCentre, Optional<BlockPos> record,
                                      int maxTickets) {
        if (maxTickets != 1 || !enabled() || record == null || record.isEmpty()) {
            return;
        }
        EntityTickOwnership.TypedUpdate update = EntityTickOwnership.poiContext();
        if (update == null) {
            return;
        }
        String holder = holder(update);
        if (holder == null) {
            return;
        }
        store.claim(recordKey(update, record.get()), new PoiClaimStore.Holding(holder,
            update.generation(), update.ordinal(), update.revision()));
    }

    /** Whether a release must be refused before the manager: only the tracked holder (same holding
     * id and generation) may hand the record back; an untracked call keeps the vanilla path. */
    public static boolean refuseForeignRelease(BlockPos record) {
        if (!enabled()) {
            return false;
        }
        EntityTickOwnership.TypedUpdate update = EntityTickOwnership.poiContext();
        if (update == null) {
            return false;
        }
        String holder = holder(update);
        if (holder == null) {
            return false;
        }
        String current = store.holderOf(recordKey(update, record));
        return current != null && !current.equals(holder);
    }

    /** Records a real release; a refused release or an unbound entry records nothing. */
    public static void noteReleaseResult(BlockPos record, boolean released) {
        if (!enabled() || !released) {
            return;
        }
        EntityTickOwnership.TypedUpdate update = EntityTickOwnership.poiContext();
        if (update == null) {
            return;
        }
        String holder = holder(update);
        if (holder == null) {
            return;
        }
        store.release(recordKey(update, record), new PoiClaimStore.Holding(holder,
            update.generation(), update.ordinal(), update.revision()));
    }
}
