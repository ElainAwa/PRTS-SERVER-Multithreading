/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.publish;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.migration.CompositeWorldIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Production coordinator wiring {@link PublishStore} and {@link ConnectionOrder} to entity
 * tracking broadcasts and Netty connection lifecycles. Short-circuits with zero allocations when
 * no async publish subscriber is registered, binds real world incarnations, and evicts unloaded
 * or removed entities so snapshots never leak. */
public final class NetworkPublishRuntime {

    private static final int DEFAULT_PENDING_BOUND = 64;
    private static final long LOCAL_WRITE_SLO_NANOS = TimeUnit.MILLISECONDS.toNanos(100L);
    private static volatile boolean ASYNC_SUBSCRIBERS_ACTIVE =
        Boolean.getBoolean("arclight.prts.asyncPublishStore");

    private static final PublishStore STORE = new PublishStore();
    private static final ConnectionOrder CONNECTION_ORDER = new ConnectionOrder(DEFAULT_PENDING_BOUND);

    private static final AtomicLong PUBLISHED_UPDATES = new AtomicLong();
    private static final AtomicLong SESSION_INVALIDATIONS = new AtomicLong();
    private static final AtomicLong WRITES_WITHIN_SLO = new AtomicLong();
    private static final AtomicLong WRITES_OVER_SLO = new AtomicLong();
    private static final AtomicLong BACKPRESSURE_EVENTS = new AtomicLong();

    private NetworkPublishRuntime() {
    }

    /** Returns true when at least one async snapshot subscriber requires live PublishStore updates. */
    public static boolean hasActiveSubscribers() {
        return ASYNC_SUBSCRIBERS_ACTIVE;
    }

    /** Enables or disables live async snapshot publication (default off when no subscriber is attached). */
    public static void setAsyncSubscribersActive(boolean active) {
        ASYNC_SUBSCRIBERS_ACTIVE = active;
    }

    /** Publishes a committed entity snapshot at the tracker broadcast point when subscribed. */
    public static PublishedSnapshot publishEntity(ServerLevel level, Entity entity) {
        if (!ASYNC_SUBSCRIBERS_ACTIVE || !KernelSettings.entityParallelFast()
            || level == null || entity == null) {
            return null;
        }
        CompositeWorldIdentity id = identityOf(level, entity);
        Vec3 delta = entity.getDeltaMovement();
        PublishedSnapshot snap = STORE.publishAfterEffect(id, level.getGameTime(),
            entity.getX(), entity.getY(), entity.getZ(),
            entity.getYRot(), entity.getXRot(),
            delta.x, delta.y, delta.z);
        PUBLISHED_UPDATES.incrementAndGet();
        return snap;
    }

    /** Offers a published revision to one player connection through ConnectionOrder. */
    public static ConnectionOrder.Send offerToConnection(String connectionId, long revision) {
        if (connectionId == null || connectionId.isEmpty() || revision < 1L) {
            return null;
        }
        ConnectionOrder.Send decision = CONNECTION_ORDER.offer(connectionId, revision);
        if (decision.decision() == ConnectionOrder.Decision.BACKPRESSURE) {
            BACKPRESSURE_EVENTS.incrementAndGet();
        }
        return decision;
    }

    /** Records local transport write completion and checks it against the 100ms transport SLO. */
    public static void recordLocalTransportWrite(String connectionId, long revision, long elapsedNanos) {
        if (connectionId != null && !connectionId.isEmpty() && revision >= 1L) {
            CONNECTION_ORDER.ack(connectionId, revision);
        }
        if (elapsedNanos <= LOCAL_WRITE_SLO_NANOS) {
            WRITES_WITHIN_SLO.incrementAndGet();
        } else {
            WRITES_OVER_SLO.incrementAndGet();
        }
    }

    /** Invalidates an entity's publish session generation on disconnect, removal, or dimension change. */
    public static long invalidateSession(ServerLevel level, Entity entity) {
        if ((!ASYNC_SUBSCRIBERS_ACTIVE && STORE.publishedObjects() == 0)
            || !KernelSettings.entityParallelFast() || level == null || entity == null) {
            return 0L;
        }
        SESSION_INVALIDATIONS.incrementAndGet();
        return STORE.invalidateSession(identityOf(level, entity));
    }

    /** Removes a permanently removed or unloaded entity's snapshot and generation from the publish store. */
    public static void evictRemovedEntity(ServerLevel level, Entity entity) {
        if (STORE.publishedObjects() == 0 || level == null || entity == null) {
            return;
        }
        STORE.evict(identityOf(level, entity));
    }

    /** Reads the last committed snapshot for one entity under a caller's session generation. */
    public static PublishStore.Read readCommitted(ServerLevel level, Entity entity, long readerGeneration) {
        return STORE.readCommitted(identityOf(level, entity), readerGeneration);
    }

    public static CompositeWorldIdentity identityOf(ServerLevel level, Entity entity) {
        String worldId = level.dimension().location().toString();
        long incarnation = EntityTickOwnership.worldIncarnationOfLevel(level);
        if (incarnation <= 0L && (Object) level instanceof MultiWorldTickRuntime.WorldTickBridge wb) {
            incarnation = wb.prts$worldIncarnation();
        }
        if (incarnation <= 0L) {
            incarnation = 1L;
        }
        java.util.UUID uuid = entity.getUUID();
        return new CompositeWorldIdentity(worldId, incarnation, uuid.getMostSignificantBits(),
            uuid.getLeastSignificantBits());
    }

    public static PublishStore store() {
        return STORE;
    }

    public static ConnectionOrder connectionOrder() {
        return CONNECTION_ORDER;
    }

    public static long publishedUpdates() {
        return PUBLISHED_UPDATES.get();
    }

    public static long sessionInvalidations() {
        return SESSION_INVALIDATIONS.get();
    }

    public static long writesWithinSlo() {
        return WRITES_WITHIN_SLO.get();
    }

    public static long writesOverSlo() {
        return WRITES_OVER_SLO.get();
    }

    public static long backpressureEvents() {
        return BACKPRESSURE_EVENTS.get();
    }
}
