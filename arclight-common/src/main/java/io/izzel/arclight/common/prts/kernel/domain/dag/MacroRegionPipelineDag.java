/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.dag;

import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;

/**
 * Full-tick macro-region pipeline DAG backed by {@link FlatDagScheduler}. Connects each active
 * macro-region's causal chain ({@code ScheduledTick -> RandomTick -> Entity -> PartitionedCommit ->
 * BlockEntity -> TrackerPack}) and inserts cross-region Halo edges only between boundary-adjacent
 * macro-regions so disjoint regions advance across stages without full-server barriers.
 */
public final class MacroRegionPipelineDag {

    public enum Stage {
        SCHEDULED_TICK(0),
        RANDOM_TICK(1),
        ENTITY(2),
        PARTITIONED_COMMIT(3),
        BLOCK_ENTITY(4),
        TRACKER_PACK(5);

        public static final int COUNT = 6;
        private final int ordinalIndex;

        Stage(int ordinalIndex) {
            this.ordinalIndex = ordinalIndex;
        }

        public int index() {
            return ordinalIndex;
        }

        public static Stage ofIndex(int index) {
            return values()[index];
        }
    }

    /** Frozen pipeline plan over {@code regionCount} macro-regions and active stages. */
    public static final class Plan {
        private final int regionCount;
        private final int activeStageMask;
        private final int[] nodeRegion;
        private final int[] nodeStage;
        private final FlatDagScheduler.Graph graph;

        Plan(int regionCount, int activeStageMask, int[] nodeRegion, int[] nodeStage,
             FlatDagScheduler.Graph graph) {
            this.regionCount = regionCount;
            this.activeStageMask = activeStageMask;
            this.nodeRegion = nodeRegion;
            this.nodeStage = nodeStage;
            this.graph = graph;
        }

        public int regionCount() {
            return regionCount;
        }

        public int activeStageMask() {
            return activeStageMask;
        }

        public int nodeCount() {
            return graph.nodeCount();
        }

        public int edgeCount() {
            return graph.edgeCount();
        }

        public int longestPathDepth() {
            return graph.longestPathDepth();
        }

        public int regionOfNode(int nodeId) {
            return nodeRegion[nodeId];
        }

        public Stage stageOfNode(int nodeId) {
            return Stage.ofIndex(nodeStage[nodeId]);
        }

        public FlatDagScheduler.Graph graph() {
            return graph;
        }
    }

    private static final AtomicLong PIPELINES_EXECUTED = new AtomicLong();
    private static final AtomicLong PARTITIONED_COMMITS = new AtomicLong();

    private MacroRegionPipelineDag() {
    }

    /** Builds a full-tick macro-region pipeline DAG. {@code activeStageMask} selects which stages
     * are present (bit {@code 1 << stage.index()}); {@code boundaryAdjacencyMasks[r]} is a bitmask
     * of other macro-regions that share an active boundary Halo with {@code r}. */
    public static Plan buildPlan(int regionCount, int activeStageMask, long[] boundaryAdjacencyMasks) {
        if (regionCount <= 0 || activeStageMask == 0) {
            return new Plan(0, 0, new int[0], new int[0],
                FlatDagScheduler.Graph.build(0, new int[0], new int[0], 0));
        }
        int cappedRegions = Math.min(regionCount, 64);
        int[] stages = new int[Stage.COUNT];
        int stageCount = 0;
        for (int s = 0; s < Stage.COUNT; s++) {
            if ((activeStageMask & (1 << s)) != 0) {
                stages[stageCount++] = s;
            }
        }
        int totalNodes = cappedRegions * stageCount;
        int[] nodeRegion = new int[totalNodes];
        int[] nodeStage = new int[totalNodes];
        int[][] nodeIdOf = new int[cappedRegions][Stage.COUNT];
        for (int r = 0; r < cappedRegions; r++) {
            java.util.Arrays.fill(nodeIdOf[r], -1);
            for (int si = 0; si < stageCount; si++) {
                int id = r * stageCount + si;
                int st = stages[si];
                nodeRegion[id] = r;
                nodeStage[id] = st;
                nodeIdOf[r][st] = id;
            }
        }
        IntArrayList from = new IntArrayList(totalNodes * 2);
        IntArrayList to = new IntArrayList(totalNodes * 2);
        for (int r = 0; r < cappedRegions; r++) {
            for (int si = 0; si + 1 < stageCount; si++) {
                from.add(r * stageCount + si);
                to.add(r * stageCount + si + 1);
            }
        }
        if (boundaryAdjacencyMasks != null) {
            int n = Math.min(cappedRegions, boundaryAdjacencyMasks.length);
            for (int r = 0; r < n; r++) {
                long adj = boundaryAdjacencyMasks[r] & ~(1L << r);
                while (adj != 0L) {
                    int nb = Long.numberOfTrailingZeros(adj);
                    adj &= adj - 1L;
                    if (nb >= cappedRegions) {
                        continue;
                    }
                    // Orient cross-region boundary halo between consecutive phases so adjacent
                    // macro-regions do not collide across stage boundaries while disjoint regions
                    // pipeline freely without global synchronization.
                    for (int si = 0; si + 1 < stageCount; si++) {
                        int srcNode = r * stageCount + si;
                        int dstNode = nb * stageCount + (si + 1);
                        from.add(srcNode);
                        to.add(dstNode);
                    }
                }
            }
        }
        FlatDagScheduler.Graph graph = FlatDagScheduler.Graph.build(
            totalNodes, from.elements(), to.elements(), from.size());
        return new Plan(cappedRegions, activeStageMask, nodeRegion, nodeStage, graph);
    }

    /** Executes {@code plan} over {@code pool}, invoking {@code stageRunner.accept(regionId, stage)}
     * as soon as each region's true predecessors and boundary halos complete. */
    public static void execute(WorkerPool pool, Plan plan, BiConsumer<Integer, Stage> stageRunner,
                               boolean allowHostSteal) {
        if (plan == null || plan.nodeCount() == 0 || stageRunner == null) {
            return;
        }
        PIPELINES_EXECUTED.incrementAndGet();
        FlatDagScheduler.execute(pool, plan.graph(),
            nodeId -> stageRunner.accept(plan.regionOfNode(nodeId), plan.stageOfNode(nodeId)),
            false, allowHostSteal);
    }

    /** Launches {@code plan} asynchronously on {@code pool} for overlapping host work. */
    public static FlatDagScheduler.Execution launchAsync(WorkerPool pool, Plan plan,
                                                         BiConsumer<Integer, Stage> stageRunner) {
        if (plan == null || plan.nodeCount() == 0 || stageRunner == null) {
            return null;
        }
        PIPELINES_EXECUTED.incrementAndGet();
        return FlatDagScheduler.launchAsync(pool, plan.graph(),
            nodeId -> stageRunner.accept(plan.regionOfNode(nodeId), plan.stageOfNode(nodeId)));
    }

    public static void notePartitionedCommit() {
        PARTITIONED_COMMITS.incrementAndGet();
    }

    public static long pipelinesExecuted() {
        return PIPELINES_EXECUTED.get();
    }

    public static long partitionedCommits() {
        return PARTITIONED_COMMITS.get();
    }
}
