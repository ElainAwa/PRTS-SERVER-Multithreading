/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/** The owner-body answer to which keyed shared stream a level draw belongs to. The context is set
 * only while one owner body runs and names a stable world seed and dimension, the business kind and
 * the object identity; it is never a thread id, an object hash or the clock. */
public final class OwnerRandomContext {

    /** One owner body's stream components. */
    record Row(long worldSeed, String worldIdentity, String dimension, String business,
               long objectIdentity, int entityId) {

        Row(long worldSeed, String worldIdentity, String dimension, String business,
            long objectIdentity) {
            this(worldSeed, worldIdentity, dimension, business, objectIdentity, -1);
        }
    }

    private static final ThreadLocal<Row> CURRENT = new ThreadLocal<>();

    private OwnerRandomContext() {
    }

    /** Enters a keyed stream context for a non-entity domain (ticks, random ticks, block entities). */
    public static void enter(ServerLevel level, String business, long objectIdentity) {
        if (level == null || business == null || business.isEmpty()) {
            exit();
            return;
        }
        String dimension = level.dimension().location().toString();
        enter(new Row(level.getSeed(), dimension, dimension, business, objectIdentity, -1));
    }

    static void enter(ServerLevel level, Entity entity, String business) {
        if (level == null || entity == null || business == null || business.isEmpty()) {
            exit();
            return;
        }
        String dimension = level.dimension().location().toString();
        enter(new Row(level.getSeed(), dimension, dimension, business,
            objectIdentity(entity.getUUID()), entity.getId()));
    }

    static void enter(Row row) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.ownerRandomContext = row;
            return;
        }
        CURRENT.set(row);
    }

    public static void exit() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.ownerRandomContext = null;
            return;
        }
        CURRENT.remove();
    }

    static Row current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (Row) wt.ownerRandomContext;
        }
        return CURRENT.get();
    }

    /** A UUID pair folded into one stable long; never the Java object hash or an identity hash. */
    static long objectIdentity(UUID uuid) {
        return uuid.getMostSignificantBits()
            ^ Long.rotateLeft(uuid.getLeastSignificantBits(), 32);
    }
}
