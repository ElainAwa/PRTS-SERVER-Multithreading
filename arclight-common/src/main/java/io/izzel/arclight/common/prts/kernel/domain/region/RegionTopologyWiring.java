/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Per-world 8-connected macro-region topology registry shared by readouts and schedulers. */
public final class RegionTopologyWiring {

    private static final class AsyncObserver {
        final AtomicReference<ChunkHolder[]> pending = new AtomicReference<>();
        final AtomicBoolean running = new AtomicBoolean();
    }

    private static final ConcurrentHashMap<String, RegionTopology> TOPOLOGIES =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, AsyncObserver> ASYNC_OBSERVERS =
        new ConcurrentHashMap<>();

    private RegionTopologyWiring() {
    }

    /** Updates the world's topology and lock-free macro-region snapshot from loaded chunks. */
    public static void observe(String worldId, long[] chunks) {
        if (worldId == null || chunks == null) {
            return;
        }
        RegionTopology topology = TOPOLOGIES.computeIfAbsent(worldId, RegionTopology::new);
        topology.syncObserved(chunks);
    }

    /** Updates the world's macro-region snapshot from an array of ticking {@link ChunkHolder}s. */
    public static void observeChunkHolders(String worldId, ChunkHolder[] holders) {
        if (worldId == null || holders == null) {
            return;
        }
        int n = holders.length;
        long[] packed = new long[n];
        int size = 0;
        for (int i = 0; i < n; i++) {
            ChunkHolder h = holders[i];
            if (h != null) {
                ChunkPos cp = h.getPos();
                packed[size++] = RegionTopology.pack(cp.x, cp.z);
            }
        }
        if (size != n) {
            packed = java.util.Arrays.copyOf(packed, size);
        }
        observe(worldId, packed);
    }

    /** Offloads ticking-holder macro-region regrouping onto {@code pool} with single-flight
     * coalescing so rapid chunk churn during exploration never blocks the server thread. */
    public static void observeChunkHoldersAsync(WorkerPool pool, String worldId, ChunkHolder[] holders) {
        if (worldId == null || holders == null) {
            return;
        }
        if (pool == null || !pool.accepting() || pool.count() < 1) {
            observeChunkHolders(worldId, holders);
            return;
        }
        AsyncObserver obs = ASYNC_OBSERVERS.computeIfAbsent(worldId, ignored -> new AsyncObserver());
        obs.pending.set(holders);
        if (!obs.running.compareAndSet(false, true)) {
            return;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    while (true) {
                        ChunkHolder[] batch = obs.pending.getAndSet(null);
                        if (batch != null) {
                            observeChunkHolders(worldId, batch);
                        }
                        obs.running.set(false);
                        if (obs.pending.get() == null || !obs.running.compareAndSet(false, true)) {
                            return;
                        }
                    }
                } catch (Throwable ignored) {
                    obs.running.set(false);
                }
            }
        };
        if (!pool.submitFast(task)) {
            task.run();
        }
    }

    /** Evicts cached topology state for an unloaded world. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            TOPOLOGIES.remove(worldId);
            ASYNC_OBSERVERS.remove(worldId);
        }
    }

    public static RegionTopology topology(String worldId) {
        return worldId == null ? null : TOPOLOGIES.get(worldId);
    }

    /** Returns the latest lock-free macro-region snapshot for {@code worldId}, or null. */
    public static RegionTopology.MacroRegionSnapshot snapshot(String worldId) {
        RegionTopology topology = worldId == null ? null : TOPOLOGIES.get(worldId);
        return topology == null ? null : topology.snapshot();
    }

    public static void resetReadout(String worldId) {
        RegionTopology topology = worldId == null ? null : TOPOLOGIES.get(worldId);
        if (topology != null) {
            topology.resetReadout();
        }
    }

    public static void clear() {
        TOPOLOGIES.clear();
        ASYNC_OBSERVERS.clear();
    }
}
