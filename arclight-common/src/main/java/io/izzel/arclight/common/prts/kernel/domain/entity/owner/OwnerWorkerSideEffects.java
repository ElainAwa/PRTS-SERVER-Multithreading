/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/** Per-actor deferred side-effect collector bound while an entity owner body executes on a worker.
 * Foreign pushes, particle/sound/event broadcasts, and deferred entity spawns stay lazily allocated
 * (zero allocation on clean ticks) and flush in deterministic frozen seat order on the server
 * thread before the actor's publishing lease is released. */
public final class OwnerWorkerSideEffects {

    /** Deferred velocity push targeting another entity. */
    record PushIntent(Entity target, double dx, double dy, double dz) {
    }

    /** Deferred entity spawn to materialize in seat order on the server thread. */
    record SpawnIntent(ServerLevel level, Entity entity, CreatureSpawnEvent.SpawnReason reason,
                       boolean withPassengers) {
    }

    private static final AtomicInteger NON_WORKER_BINDINGS = new AtomicInteger();
    private static final ThreadLocal<OwnerWorkerSideEffects> FALLBACK = new ThreadLocal<>();

    private final Entity actor;
    private final int[] componentMembers;
    private List<PushIntent> pushes;
    private List<Runnable> broadcasts;
    private List<SpawnIntent> spawns;
    private CreatureSpawnEvent.SpawnReason pendingSpawnReason;

    OwnerWorkerSideEffects(Entity actor, int[] componentMembers) {
        this.actor = actor;
        this.componentMembers = componentMembers;
    }

    /** Binds a fresh side-effect collector to the current worker thread and returns the prior one. */
    public static OwnerWorkerSideEffects bind(Entity actor, int[] componentMembers) {
        OwnerWorkerSideEffects next = new OwnerWorkerSideEffects(actor, componentMembers);
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            OwnerWorkerSideEffects prior = (OwnerWorkerSideEffects) wt.ownerSideEffects;
            wt.ownerSideEffects = next;
            return prior;
        }
        OwnerWorkerSideEffects prior = FALLBACK.get();
        if (prior == null) {
            NON_WORKER_BINDINGS.incrementAndGet();
        }
        FALLBACK.set(next);
        return prior;
    }

    /** Restores the prior side-effect collector and returns the finished collector if non-empty. */
    public static OwnerWorkerSideEffects unbind(OwnerWorkerSideEffects prior) {
        OwnerWorkerSideEffects finished;
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            finished = (OwnerWorkerSideEffects) wt.ownerSideEffects;
            wt.ownerSideEffects = prior;
        } else {
            finished = FALLBACK.get();
            if (prior == null) {
                FALLBACK.remove();
                if (finished != null) {
                    NON_WORKER_BINDINGS.decrementAndGet();
                }
            } else {
                FALLBACK.set(prior);
            }
        }
        return finished != null && finished.hasAny() ? finished : null;
    }

    /** Returns the active collector on this thread, or null on the server thread / outside bodies. */
    public static OwnerWorkerSideEffects current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (OwnerWorkerSideEffects) wt.ownerSideEffects;
        }
        if (NON_WORKER_BINDINGS.get() == 0) {
            return null;
        }
        return FALLBACK.get();
    }

    /** Whether the calling thread is inside an active worker entity owner body. */
    public static boolean active() {
        return current() != null;
    }

    /** Whether the target entity belongs to the same conflict-ordered component as the active actor. */
    public static boolean inSameComponent(Entity target) {
        OwnerWorkerSideEffects frame = current();
        if (frame == null || target == null) {
            return false;
        }
        if (target == frame.actor) {
            return true;
        }
        int[] members = frame.componentMembers;
        if (members == null) {
            return false;
        }
        int id = target.getId();
        for (int member : members) {
            if (member == id) {
                return true;
            }
        }
        return false;
    }

    /** Defers a push directed at a foreign entity so neighboring deltaMovement never races. */
    public static boolean deferPushIfForeign(Entity target, double dx, double dy, double dz) {
        OwnerWorkerSideEffects frame = current();
        if (frame == null || target == null || target == frame.actor) {
            return false;
        }
        if (dx == 0.0D && dy == 0.0D && dz == 0.0D) {
            return true;
        }
        if (frame.pushes == null) {
            frame.pushes = new ArrayList<>(4);
        }
        frame.pushes.add(new PushIntent(target, dx, dy, dz));
        StageCounters.note("ownerDeferredPush");
        return true;
    }

    /** Defers a particle, sound, or entity-event broadcast to flush on the server thread in seat order. */
    public static boolean deferBroadcast(Runnable action) {
        OwnerWorkerSideEffects frame = current();
        if (frame == null || action == null) {
            return false;
        }
        if (frame.broadcasts == null) {
            frame.broadcasts = new ArrayList<>(4);
        }
        frame.broadcasts.add(action);
        StageCounters.note("ownerDeferredBroadcast");
        return true;
    }

    /** Stores a worker-local Bukkit SpawnReason without racing on ServerLevel's shared field. */
    public static boolean pushSpawnReasonIfWorker(CreatureSpawnEvent.SpawnReason reason) {
        OwnerWorkerSideEffects frame = current();
        if (frame == null) {
            return false;
        }
        frame.pendingSpawnReason = reason;
        return true;
    }

    /** Reads the worker-local pending SpawnReason if called inside a worker body. */
    public static CreatureSpawnEvent.SpawnReason peekSpawnReasonIfWorker() {
        OwnerWorkerSideEffects frame = current();
        return frame == null ? null : frame.pendingSpawnReason;
    }

    /** Pops and clears the worker-local pending SpawnReason for an addFreshEntity call. */
    public static CreatureSpawnEvent.SpawnReason takeSpawnReason() {
        OwnerWorkerSideEffects frame = current();
        if (frame == null) {
            return null;
        }
        CreatureSpawnEvent.SpawnReason reason = frame.pendingSpawnReason;
        frame.pendingSpawnReason = null;
        return reason;
    }

    /** Defers an entity spawn to materialize on the server thread in seat order. */
    public static boolean deferSpawn(ServerLevel level, Entity entity,
                                     CreatureSpawnEvent.SpawnReason reason,
                                     boolean withPassengers) {
        OwnerWorkerSideEffects frame = current();
        if (frame == null || level == null || entity == null) {
            return false;
        }
        if (frame.spawns == null) {
            frame.spawns = new ArrayList<>(2);
        }
        frame.spawns.add(new SpawnIntent(level, entity, reason, withPassengers));
        StageCounters.note("ownerDeferredSpawn");
        return true;
    }

    /** Runs a guarded cross-component or world mutation synchronously on the parked host thread. */
    public static <T> T runOnHost(Supplier<T> action) {
        StageCounters.note("ownerHostWriteGate");
        return OwnerHostEventDispatch.callOnHost(action);
    }

    boolean hasAny() {
        return (pushes != null && !pushes.isEmpty())
            || (broadcasts != null && !broadcasts.isEmpty())
            || (spawns != null && !spawns.isEmpty());
    }

    /** Returns true when this collector holds any host-bound spawns, broadcasts, or remaining pushes. */
    public boolean hasHostOnlyEffects() {
        return (spawns != null && !spawns.isEmpty())
            || (broadcasts != null && !broadcasts.isEmpty())
            || (pushes != null && !pushes.isEmpty());
    }

    int pushCount() {
        return pushes == null ? 0 : pushes.size();
    }

    int broadcastCount() {
        return broadcasts == null ? 0 : broadcasts.size();
    }

    int spawnCount() {
        return spawns == null ? 0 : spawns.size();
    }

    /** Applies pure region-local non-player velocity pushes whose targets reside inside
     * {@code regionId} on a worker thread holding exclusive write rights to that macro-region.
     * Any cross-region or player-targeted pushes remain queued for deterministic host flush. */
    public int flushRegionLocalOnWorker(
            io.izzel.arclight.common.prts.kernel.domain.region.RegionTopology.MacroRegionSnapshot topo,
            int regionId) {
        if (pushes == null || pushes.isEmpty() || topo == null || regionId < 0) {
            return 0;
        }
        int applied = 0;
        List<PushIntent> remaining = null;
        for (int i = 0, n = pushes.size(); i < n; i++) {
            PushIntent intent = pushes.get(i);
            Entity target = intent.target();
            if (target.isRemoved()) {
                continue;
            }
            boolean localNonPlayer = !(target instanceof net.minecraft.world.entity.player.Player)
                && topo.macroRegionOf(target.getBlockX() >> 4, target.getBlockZ() >> 4) == regionId;
            if (localNonPlayer) {
                target.push(intent.dx(), intent.dy(), intent.dz());
                applied++;
            } else {
                if (remaining == null) {
                    remaining = new ArrayList<>(2);
                }
                remaining.add(intent);
            }
        }
        pushes.clear();
        if (remaining != null) {
            pushes.addAll(remaining);
        }
        return applied;
    }

    /** Flushes remaining host-bound side effects on the server thread in deterministic recording order. */
    public void flushOnServerThread() {
        if (pushes != null && !pushes.isEmpty()) {
            for (int i = 0, n = pushes.size(); i < n; i++) {
                PushIntent intent = pushes.get(i);
                if (!intent.target().isRemoved()) {
                    intent.target().push(intent.dx(), intent.dy(), intent.dz());
                }
            }
            pushes.clear();
        }
        if (spawns != null && !spawns.isEmpty()) {
            for (int i = 0, n = spawns.size(); i < n; i++) {
                SpawnIntent intent = spawns.get(i);
                materializeSpawn(intent);
            }
            spawns.clear();
        }
        if (broadcasts != null && !broadcasts.isEmpty()) {
            for (int i = 0, n = broadcasts.size(); i < n; i++) {
                broadcasts.get(i).run();
            }
            broadcasts.clear();
        }
    }

    private static void materializeSpawn(SpawnIntent intent) {
        ServerLevel level = intent.level();
        Entity entity = intent.entity();
        if (entity.isRemoved()) {
            return;
        }
        if (intent.reason() != null) {
            ((io.izzel.arclight.common.bridge.core.world.level.WorldBridge) level)
                .bridge$pushAddEntityReason(intent.reason());
        }
        if (intent.withPassengers()) {
            level.tryAddFreshEntityWithPassengers(entity);
        } else {
            level.addFreshEntity(entity);
        }
    }
}
