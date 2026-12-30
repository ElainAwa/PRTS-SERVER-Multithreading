/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.PreparedWave;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.SuperIsland;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime.WorkUnit;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.WaveClaimBoard;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

/** Checks isolation between singleton waves and between shards sharing one island ID. */
public final class ModShardChecks {
    private static final String WORLD = "check";
    private static final ModDomain.Kind ENTITY = ModDomain.Kind.ENTITY;
    private static final ModDomain.Tier REGION = ModDomain.Tier.L2_REGION;

    public static void main(String[] args) {
        try {
            singleton();
            strictBounds();
            multiSeed();
            System.out.println("Mod shard checks passed");
        } finally {
            AdaptiveFootprintRegistry.evictWorld(WORLD);
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static SuperIsland island(int id, List<WorkUnit> units, LongOpenHashSet footprint) {
        return new SuperIsland(id, units, new String[0], footprint, "footprint", "check", REGION);
    }

    private static PreparedWave wave(SuperIsland... islands) {
        return new PreparedWave(WORLD, islands, null, true, 0);
    }

    private static void singleton() {
        var a = wave(island(0, List.of(), LongOpenHashSet.of(10L)));
        var b = wave(island(0, List.of(), LongOpenHashSet.of(20L)));
        var board = WaveClaimBoard.forWaves(WORLD, a, b);
        check(board.tryAuthorize(0, 20L) == 1 && board.tryAuthorize(1, 10L) == 0, "singleton claimed");
        check(board.tryAuthorize(1, 30L) == 1 && board.tryAuthorize(0, 30L) == 1, "dynamic claim lost");
        var shared = wave(island(0, List.of(), LongOpenHashSet.of(5L)),
            island(1, List.of(), LongOpenHashSet.of(5L, 6L)));
        board = WaveClaimBoard.forWaves(WORLD, a, shared);
        check(board.tryAuthorize(0, 5L) == WaveClaimBoard.MULTI_OWNER, "shared sentinel");
        check(board.tryAuthorize(0, 6L) == 2, "secondary offset");
    }

    private static ModWaveScope scope(LongOpenHashSet footprint, WaveClaimBoard board) {
        return new ModWaveScope(null, WORLD, 0, "footprint", "check", ENTITY, REGION, 1L, footprint, board);
    }

    private static void denied(ModWaveScope scope, long chunk) {
        try {
            scope.authorizeChunkWrite(chunk);
            throw new AssertionError("unexpected write " + chunk);
        } catch (ModWaveScope.CrossIslandWriteException conflict) {
            check(conflict.chunkKey() == chunk, "wrong conflict key");
        }
    }

    private static void strictBounds() {
        var board = new WaveClaimBoard(WORLD, null);
        var parent = scope(LongOpenHashSet.of(0L, 3L), board);
        var first = parent.forkSubShard(0L, 1);
        var second = parent.forkSubShard(3L, 0);
        check(first.authorizeChunkWrite(0L) && second.authorizeChunkWrite(3L), "own write");
        denied(first, 1L);
        denied(first, 3L);
        denied(first.forkSubShardBox(-4, 4, -4, 4), 3L);
        denied(first, 100L);
        denied(second, 100L);
        check(board.tryAuthorize(1, 100L) == 1, "denied write created a claim");
        check(parent.authorizeChunkWrite(50L), "unsplit dynamic claim");
    }

    private static void multiSeed() {
        List<WorkUnit> units = new ArrayList<>();
        var footprint = new LongOpenHashSet();
        for (int i = 0; i < 12; i++) {
            long[] seeds = i == 0 ? new long[]{0L, 1L, 2L, 3L} : new long[]{4L * i};
            int halo = i == 0 ? 1 : 0;
            units.add(new WorkUnit(WORLD, "entity", ENTITY, REGION, "", "", seeds, halo, () -> {}));
            for (long key : seeds) {
                for (int dx = -halo; dx <= halo; dx++) {
                    for (int dz = -halo; dz <= halo; dz++) {
                        footprint.add(ChunkPos.asLong((int) key + dx, dz));
                    }
                }
            }
        }
        AdaptiveFootprintRegistry.recordChunk(WORLD, units.get(2).adaptiveKey(), 12L);
        var plan = ModTopologyWaveRuntime.buildChunkDagPlan(WORLD, island(0, units, footprint));
        check(plan != null, "lost unrelated shard parallelism");
        int[] ids = new int[12];
        for (int i = 0; i < plan.chunkKeys.length; i++) {
            ids[(int) plan.chunkKeys[i] / 4] = i;
        }
        for (int i : new int[]{0, 2}) {
            int u = ids[i];
            int v = ids[i + 1];
            check(plan.graph.hasEdge(u, v) ^ plan.graph.hasEdge(v, u), "missing shard dependency");
            var child = plan.forkScope(scope(footprint, new WaveClaimBoard(WORLD, null)), u);
            check(child.authorizeChunkWrite(plan.chunkKeys[v]), "far edge of shard");
        }
    }
}
