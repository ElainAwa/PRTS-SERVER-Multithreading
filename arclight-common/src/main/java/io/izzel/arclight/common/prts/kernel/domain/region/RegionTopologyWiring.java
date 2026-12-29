/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Publishes one eight-connected region topology per world incarnation. */
public final class RegionTopologyWiring {
    private static final ConcurrentHashMap<String, Observer> OBSERVERS = new ConcurrentHashMap<>();

    private RegionTopologyWiring() {
    }

    /** Updates the world's topology and lock-free macro-region snapshot from loaded chunks. */
    public static void observe(String worldId, long[] chunks) {
        if (worldId != null && chunks != null) {
            OBSERVERS.computeIfAbsent(worldId, Observer::new).replace(chunks);
        }
    }

    /** Upgrades a holder snapshot to a synchronous observation. */
    public static void observeChunkHolders(String worldId, ChunkHolder[] holders) {
        if (worldId != null && holders != null) {
            OBSERVERS.computeIfAbsent(worldId, Observer::new).replace(pack(holders));
        }
    }

    /**
     * Coalesces successive immutable ticking-holder arrays while the worker regroups chunks.
     *
     * <p>Only the caller looks up the world by name. A late worker can update its detached
     * topology but cannot restore a world after unload or modify a replacement world.
     */
    public static void observeChunkHoldersAsync(WorkerPool pool, String worldId, ChunkHolder[] holders) {
        if (worldId == null || holders == null) {
            return;
        }
        if (pool == null || !pool.accepting() || pool.count() < 1) {
            observeChunkHolders(worldId, holders);
            return;
        }
        Observer observer = OBSERVERS.computeIfAbsent(worldId, Observer::new);
        observer.pending.set(holders);
        if (observer.running.compareAndSet(false, true) && !pool.submitFast(observer)) {
            observer.run();
        }
    }

    /** Detaches a world and all of its outstanding observations. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            OBSERVERS.remove(worldId);
        }
    }

    public static RegionTopology topology(String worldId) {
        Observer observer = worldId == null ? null : OBSERVERS.get(worldId);
        return observer == null ? null : observer.topology;
    }

    public static RegionTopology.MacroRegionSnapshot snapshot(String worldId) {
        RegionTopology topology = topology(worldId);
        return topology == null ? null : topology.snapshot();
    }

    public static void resetReadout(String worldId) {
        RegionTopology topology = topology(worldId);
        if (topology != null) {
            topology.resetReadout();
        }
    }

    public static void clear() {
        OBSERVERS.clear();
    }

    private static long[] pack(ChunkHolder[] holders) {
        long[] packed = new long[holders.length];
        int size = 0;
        for (ChunkHolder holder : holders) {
            if (holder != null) {
                ChunkPos pos = holder.getPos();
                packed[size++] = RegionTopology.pack(pos.x, pos.z);
            }
        }
        return size == packed.length ? packed : Arrays.copyOf(packed, size);
    }

    private static final class Observer implements WorkerPool.DropAware {
        final RegionTopology topology;
        final AtomicReference<ChunkHolder[]> pending = new AtomicReference<>();
        final AtomicBoolean running = new AtomicBoolean();

        Observer(String worldId) {
            topology = new RegionTopology(worldId);
        }

        void replace(long[] chunks) {
            synchronized (topology) {
                pending.set(null);
                topology.syncObserved(chunks);
            }
        }

        @Override
        public void dropped() {
            // The host only submits when the holder array changes. Finish the last snapshot
            // on rejection or shutdown, even if the next pool sees an identical array.
            run();
        }

        @Override
        public void run() {
            do {
                try {
                    // Serialize taking the pending snapshot with synchronous replacement.
                    synchronized (topology) {
                        ChunkHolder[] batch = pending.getAndSet(null);
                        if (batch != null) {
                            topology.syncObserved(pack(batch));
                        }
                    }
                } finally {
                    running.set(false);
                }
            } while (pending.get() != null && running.compareAndSet(false, true));
        }
    }
}
