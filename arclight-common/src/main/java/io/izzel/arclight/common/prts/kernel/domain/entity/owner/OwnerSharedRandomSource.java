/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.random.SharedStream;
import io.izzel.arclight.common.prts.kernel.random.SharedStreamTable;
import io.izzel.arclight.common.prts.kernel.random.StreamKey;
import io.izzel.arclight.common.prts.kernel.random.StreamState;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

import java.util.List;

/** The level's one random field routed to keyed shared streams: a draw of an owner body goes to the
 * stream its business/object identity names, while a draw outside an owner body keeps the upstream
 * host source. A stream is created once per key and persists in this table; it is never re-derived or
 * reseeded, and its snapshot is the stream position the world can save. */
public final class OwnerSharedRandomSource implements RandomSource {

    private record DetachedStream(int entityId, RandomSource stream) {
    }

    private final RandomSource base;
    private final SharedStreamTable table = new SharedStreamTable();
    private final ConcurrentInt2ObjectMap<SharedStream> preparedEntityStreams =
        new ConcurrentInt2ObjectMap<>();
    private final ThreadLocal<DetachedStream> detachedCurrent = new ThreadLocal<>();
    private volatile String cachedDimension;

    public OwnerSharedRandomSource(RandomSource base) {
        this.base = base;
    }

    private RandomSource routed() {
        OwnerRandomContext.Row row = OwnerRandomContext.current();
        if (row == null) {
            // A draw outside an owner body inside a read node would move the host's shared stream
            // without the row program that must order it: the fence refuses it before the draw.
            io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.fence(
                io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.Refusal
                    .DRAW);
            return base;
        }
        if (row.entityId() >= 0 && "entity".equals(row.business())) {
            SharedStream cached = preparedEntityStreams.get(row.entityId());
            if (cached != null) {
                return cached;
            }
            DetachedStream detached = detachedCurrent.get();
            if (detached != null) {
                if (detached.entityId() == row.entityId()) {
                    return detached.stream();
                }
                detachedCurrent.remove();
            }
        }
        StreamKey key = StreamKey.of(row.worldSeed(), row.worldIdentity(),
            row.dimension(), row.business(), row.objectIdentity());
        SharedStream stream = table.stream(key);
        if (row.entityId() >= 0 && "entity".equals(row.business())) {
            preparedEntityStreams.put(row.entityId(), stream);
        }
        return stream;
    }

    /** Clears an unloaded or destroyed entity from the id cache, also retiring its UUID stream when destroyed. */
    public void onEntityRemoved(int entityId, boolean destroyed) {
        if (entityId < 0) {
            return;
        }
        SharedStream evicted = preparedEntityStreams.remove(entityId);
        if (destroyed) {
            if (evicted != null) {
                table.remove(evicted.key());
            }
            OwnerRandomContext.Row cur = OwnerRandomContext.current();
            if (cur != null && cur.entityId() == entityId && "entity".equals(cur.business())) {
                SharedStream detached = evicted != null ? evicted : new SharedStream(
                    StreamKey.of(cur.worldSeed(), cur.worldIdentity(),
                        cur.dimension(), cur.business(), cur.objectIdentity()));
                detachedCurrent.set(new DetachedStream(entityId, detached));
            }
        }
    }

    /** Evicts a permanently destroyed entity's cached stream so dead entity UUIDs never leak. */
    public void evictDestroyedEntity(int entityId) {
        onEntityRemoved(entityId, true);
    }

    /** Thread-safe check whether an entity's stream is already cached for the default entity business. */
    public boolean isEntityPrepared(net.minecraft.world.entity.Entity entity) {
        return entity != null && preparedEntityStreams.containsKey(entity.getId());
    }

    /** Creates the row's stream on the owner thread before any body of the window runs, so the
     * bodies only read a table that no longer changes while they draw. */
    public void prepareOwnerRow(net.minecraft.server.level.ServerLevel level,
                                net.minecraft.world.entity.Entity entity, String business) {
        if (level == null || entity == null || entity.isRemoved()) {
            return;
        }
        boolean entityBusiness = "entity".equals(business);
        if (entityBusiness && preparedEntityStreams.containsKey(entity.getId())) {
            return;
        }
        String dimension = cachedDimension;
        if (dimension == null) {
            dimension = level.dimension().location().toString();
            cachedDimension = dimension;
        }
        SharedStream stream = table.stream(StreamKey.of(level.getSeed(), dimension, dimension,
            business, OwnerRandomContext.objectIdentity(entity.getUUID())));
        if (entityBusiness) {
            preparedEntityStreams.put(entity.getId(), stream);
        }
    }

    /** The persistent table of streams this level random has addressed, in first-use order. */
    public SharedStreamTable table() {
        return table;
    }

    /** The versioned stream positions a world save can store. */
    public List<StreamState> snapshot() {
        return table.snapshot();
    }

    /** Restores the stream positions of this level random; the next draws continue instead of
     * reseeding. */
    public void restore(List<StreamState> states) {
        preparedEntityStreams.clear();
        detachedCurrent.remove();
        table.restoreState(states);
    }

    @Override
    public RandomSource fork() {
        return routed().fork();
    }

    @Override
    public PositionalRandomFactory forkPositional() {
        return routed().forkPositional();
    }

    @Override
    public void setSeed(long seed) {
        if (OwnerRandomContext.current() != null) {
            // A keyed stream is addressed by its key, never reseeded by a caller inside an owner body.
            routed().setSeed(seed);
            return;
        }
        base.setSeed(seed);
    }

    @Override
    public int nextInt() {
        return routed().nextInt();
    }

    @Override
    public int nextInt(int bound) {
        return routed().nextInt(bound);
    }

    @Override
    public long nextLong() {
        return routed().nextLong();
    }

    @Override
    public boolean nextBoolean() {
        return routed().nextBoolean();
    }

    @Override
    public float nextFloat() {
        return routed().nextFloat();
    }

    @Override
    public double nextDouble() {
        return routed().nextDouble();
    }

    @Override
    public double nextGaussian() {
        return routed().nextGaussian();
    }

    @Override
    public void consumeCount(int count) {
        routed().consumeCount(count);
    }
}
