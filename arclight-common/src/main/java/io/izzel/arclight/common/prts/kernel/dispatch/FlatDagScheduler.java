/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntConsumer;

/**
 * Single lock-free CSR in-degree DAG scheduler backed by {@link WorkerPool} and
 * {@link CooperativeWait}. Replaces per-domain color barriers and private steal deques with one
 * flat primitive graph executor that runs ready successors inline for cache locality and wakes
 * pool workers on fan-out without per-node future allocation.
 */
public final class FlatDagScheduler {

    private static final VarHandle INT_ARRAY = MethodHandles.arrayElementVarHandle(int[].class);
    private static final int EMPTY_SLOT = -1;

    /** Optional external exclusivity gate (e.g. process-wide mod lanes) for selected DAG nodes. */
    @FunctionalInterface
    public interface LaneGate {
        /** Returns true if {@code nodeId} requires exclusive gating and was accepted by the gate;
         * returns false to run {@code nodeId} immediately on the normal ready queue. */
        boolean tryGate(WorkerPool pool, int nodeId, Runnable body);

        /** Returns true when {@code nodeId} may require gating; lock-free nodes returning false
         * preserve zero-overhead inline successor chaining inside worker loops. */
        default boolean isGatedNode(int nodeId) {
            return true;
        }
    }

    /** Immutable CSR representation of a static acyclic task graph. */
    public static final class Graph {
        final int nodeCount;
        final int[] initialInDegree;
        final int[] edgeHead;
        final int[] edgeTo;
        final int[] initialReady;
        private final boolean singlePath;
        private final boolean indexedRoots;
        private final int finalNode;
        // 1 requires an external permit. 2 is an internal join with ordinary predecessors only.
        final int[] heldGates;

        Graph(int nodeCount, int[] initialInDegree, int[] edgeHead, int[] edgeTo, int[] initialReady) {
            this(nodeCount, initialInDegree, edgeHead, edgeTo, initialReady, null, false);
        }

        private Graph(int nodeCount, int[] initialInDegree, int[] edgeHead, int[] edgeTo,
                      int[] initialReady, int[] heldGates, boolean indexedRoots) {
            this.indexedRoots = indexedRoots;
            this.heldGates = heldGates;
            this.nodeCount = nodeCount;
            this.initialInDegree = initialInDegree;
            this.edgeHead = edgeHead;
            this.edgeTo = edgeTo;
            this.initialReady = initialReady;
            // In an acyclic graph with one root and n - 1 edges, ruling out forks
            // proves there can be at most one ready node at any point.
            this.singlePath = heldGates == null && initialReady.length == 1
                && edgeTo.length == nodeCount - 1 && noForks(edgeHead);
            // All roots must feed the same ordinary leaf exactly once. A duplicate
            // dependency or an unrelated root would invalidate the completion count.
            this.finalNode = heldGates == null && nodeCount > 2 && initialReady.length == nodeCount - 1
                && edgeTo.length == nodeCount - 1 && initialInDegree[edgeTo[0]] == nodeCount - 1
                && edgeHead[edgeTo[0]] == edgeHead[edgeTo[0] + 1] && noForks(edgeHead)
                ? edgeTo[0] : EMPTY_SLOT;
        }

        private static boolean noForks(int[] offsets) {
            for (int i = 1; i < offsets.length; i++) {
                if (offsets[i] - offsets[i - 1] > 1) return false;
            }
            return true;
        }

        // With no permits, every non-root consumes at least one edge.
        // Equality rules out multiple inputs, including duplicate edges.
        private boolean isForest() {
            return heldGates == null && edgeCount() == nodeCount - rootCount();
        }

        /** Compares both dispatch order and dependency order for graph caches. */
        public boolean sameLayout(Graph other) {
            return this == other || (other != null && nodeCount == other.nodeCount
                && Arrays.equals(initialReady, other.initialReady)
                && Arrays.equals(edgeHead, other.edgeHead)
                && Arrays.equals(edgeTo, other.edgeTo)
                && Arrays.equals(initialInDegree, other.initialInDegree)
                && Arrays.equals(heldGates, other.heldGates));
        }

        /** Total number of nodes in this graph. */
        public int nodeCount() {
            return nodeCount;
        }

        /** Total number of directed dependency edges in this graph. */
        public int edgeCount() {
            return edgeTo.length;
        }

        /** Number of initially ready root nodes with zero in-degree. */
        public int rootCount() {
            return initialReady.length;
        }

        /** CSR start offset for outgoing edges of {@code u}. */
        public int edgeStart(int u) {
            return edgeHead[u];
        }

        /** CSR end offset (exclusive) for outgoing edges of {@code u}. */
        public int edgeEnd(int u) {
            return edgeHead[u + 1];
        }

        /** Target node of outgoing CSR edge {@code edgeIndex}. */
        public int edgeTarget(int edgeIndex) {
            return edgeTo[edgeIndex];
        }

        /** Returns true when {@code u} has no outgoing dependency edges. */
        public boolean isLeaf(int u) {
            return edgeHead[u] == edgeHead[u + 1];
        }

        /** Snapshot array of initially ready root node indices. */
        public int[] initialReadyNodes() {
            return initialReady.clone();
        }

        /** Computes the longest directed path length (number of serial layers) in this acyclic graph. */
        public int longestPathDepth() {
            if (nodeCount == 0) {
                return 0;
            }
            int[] inDeg = Arrays.copyOf(initialInDegree, nodeCount);
            int[] depth = new int[nodeCount];
            int[] queue = new int[nodeCount];
            int head = 0;
            int tail = 0;
            for (int r : initialReady) {
                queue[tail++] = r;
                depth[r] = 1;
            }
            if (heldGates != null) {
                for (int i = 0; i < nodeCount; i++) {
                    if (heldGates[i] == 1 && --inDeg[i] == 0) {
                        queue[tail++] = i;
                        depth[i] = 1;
                    }
                }
            }
            int maxDepth = 0;
            while (head < tail) {
                int u = queue[head++];
                int du = depth[u];
                if (du > maxDepth) {
                    maxDepth = du;
                }
                for (int e = edgeHead[u], end = edgeHead[u + 1]; e < end; e++) {
                    int v = edgeTo[e];
                    if (du + 1 > depth[v]) {
                        depth[v] = du + 1;
                    }
                    if (--inDeg[v] == 0) {
                        queue[tail++] = v;
                    }
                }
            }
            return maxDepth;
        }

        /** Builds a strictly acyclic chunk-neighborhood mutual-exclusion DAG over {@code chunkKeys}.
         * Every pair of chunks within Chebyshev distance {@code exclusionRadius} receives a directed
         * edge oriented by descending-weight greedy graph coloring (heaviest nodes get lowest colors
         * and launch immediately as roots). With {@code exclusionRadius == 2}, any two chunks running
         * concurrently satisfy {@code |dx| >= 3 || |dz| >= 3}. */
        public static Graph buildChunkNeighborhood(long[] chunkKeys, int[] weights, int exclusionRadius) {
            int n = chunkKeys == null ? 0 : chunkKeys.length;
            if (n == 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            int radius = Math.max(1, exclusionRadius);
            int[] uniformWriteRadii = null;
            return buildChunkNeighborhoodInternal(chunkKeys, weights, uniformWriteRadii, radius);
        }

        /** Builds a strictly acyclic radius-aware heterogeneous chunk conflict DAG over
         * {@code chunkKeys}. Two shards {@code u != v} conflict iff their write domains overlap, i.e.
         * {@code max(|dx|, |dz|) <= writeRadii[u] + writeRadii[v]}. Pure interior shards
         * ({@code writeRadii == 0}) have zero mutual conflict edges and run fully in parallel.
         * Edges are oriented by descending-weight Welsh-Powell greedy graph coloring so the heaviest
         * shards launch at layer 0 and critical-path depth stays minimal. */
        public static Graph buildHeterogeneousChunkNeighborhood(long[] chunkKeys, int[] weights,
                                                                int[] writeRadii) {
            int n = chunkKeys == null ? 0 : chunkKeys.length;
            if (n == 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            if (writeRadii == null || writeRadii.length < n) {
                return buildChunkNeighborhood(chunkKeys, weights, 2);
            }
            return buildChunkNeighborhoodInternal(chunkKeys, weights, writeRadii, -1);
        }

        // A padded rectangle eliminates hash probes in both neighborhood passes. Its size is
        // bounded by the node count even when players are spread across distant regions.
        private static final class ChunkIndex {
            private final int originX;
            private final int originZ;
            private final int stride;
            private final int[] cells;
            private final Long2IntOpenHashMap sparse;
            private final boolean wrapsCoordinates;

            ChunkIndex(long[] keys, int padding) {
                int minX = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE;
                int minZ = Integer.MAX_VALUE;
                int maxZ = Integer.MIN_VALUE;
                for (long key : keys) {
                    int x = (int) key;
                    int z = (int) (key >>> 32);
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minZ = Math.min(minZ, z);
                    maxZ = Math.max(maxZ, z);
                }
                wrapsCoordinates = minX < Integer.MIN_VALUE + padding || minZ < Integer.MIN_VALUE + padding
                    || maxX > Integer.MAX_VALUE - padding || maxZ > Integer.MAX_VALUE - padding;
                long width = (long) maxX - minX + 1 + 2L * padding;
                long depth = (long) maxZ - minZ + 1 + 2L * padding;
                long limit = Math.min(8L * keys.length, Integer.MAX_VALUE - 8L);
                if (width <= limit / depth) {
                    originX = minX - padding;
                    originZ = minZ - padding;
                    stride = (int) depth;
                    cells = new int[(int) (width * depth)];
                    sparse = null;
                } else {
                    originX = originZ = stride = 0;
                    cells = null;
                    sparse = new Long2IntOpenHashMap(Math.max(16, keys.length * 2));
                    sparse.defaultReturnValue(-1);
                }
            }

            boolean insert(long key, int node) {
                if (cells == null) {
                    return sparse.put(key, node) == -1;
                }
                int slot = offset((int) key, (int) (key >>> 32));
                if (cells[slot] != 0) {
                    return false;
                }
                cells[slot] = node + 1;
                return true;
            }

            private int offset(int x, int z) {
                return (x - originX) * stride + (z - originZ);
            }

            int get(int x, int z) {
                return cells != null ? cells[offset(x, z)] - 1
                    : sparse.get((x & 0xFFFFFFFFL) | ((long) z << 32));
            }
        }

        private static Graph buildChunkNeighborhoodInternal(long[] chunkKeys, int[] weights,
                                                            int[] writeRadii, int uniformExclusionRadius) {
            int n = chunkKeys.length;
            boolean heterogeneous = writeRadii != null;
            int[] radii = null;
            int maxShardRadius = 0;
            if (heterogeneous) {
                radii = new int[n];
                for (int i = 0; i < n; i++) {
                    int r = Math.max(0, writeRadii[i]);
                    radii[i] = r;
                    if (r > maxShardRadius) {
                        maxShardRadius = r;
                    }
                }
            }
            // Use the box index rather than visiting a square of empty cells for wide writes.
            // Make this decision before computing twice the maximum radius in int arithmetic.
            if (maxShardRadius > 2 || uniformExclusionRadius > 4) {
                return buildIntervalGraph(chunkKeys, weights, radii, uniformExclusionRadius);
            }
            // Sort nodes by weight descending (ties by write radius descending, then chunk key)
            // for Welsh-Powell greedy coloring.
            int[] order = new int[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            final int[] radiiRef = radii;
            IntArrays.quickSort(order, (int a, int b) -> {
                int wa = weights != null ? weights[a] : 1;
                int wb = weights != null ? weights[b] : 1;
                int cmp = Integer.compare(wb, wa);
                if (cmp != 0) {
                    return cmp;
                }
                if (radiiRef != null) {
                    cmp = Integer.compare(radiiRef[b], radiiRef[a]);
                    if (cmp != 0) {
                        return cmp;
                    }
                }
                return Long.compare(chunkKeys[a], chunkKeys[b]);
            });

            int padding = heterogeneous ? 2 * maxShardRadius : uniformExclusionRadius;
            ChunkIndex byKey = new ChunkIndex(chunkKeys, padding);
            if (byKey.wrapsCoordinates) {
                return buildIntervalGraph(chunkKeys, weights, radii, uniformExclusionRadius);
            }
            for (int i = 0; i < n; i++) {
                if (!byKey.insert(chunkKeys[i], i)) {
                    // Multiple shards can share a cell. A single index would hide earlier writers.
                    return buildIntervalGraph(chunkKeys, weights, radii, uniformExclusionRadius);
                }
            }
            if (heterogeneous && maxShardRadius == 0) {
                return new Graph(n, new int[n], new int[n + 1], new int[0], order);
            }

            int[] outCount = new int[n];
            int[] inDeg = new int[n];
            IntArrayList prior = new IntArrayList(32);

            // Greedy graph coloring in descending weight order.
            int[] color = new int[n];
            Arrays.fill(color, -1);
            int[] usedMark = new int[32];
            int markEpoch = 0;
            for (int oi = 0; oi < n; oi++) {
                int u = order[oi];
                int searchR = heterogeneous ? (radii[u] + maxShardRadius) : uniformExclusionRadius;
                if (searchR <= 0) {
                    color[u] = 0;
                    continue;
                }
                long ck = chunkKeys[u];
                int cx = (int) ck;
                int cz = (int) (ck >>> 32);
                int ru = heterogeneous ? radii[u] : 0;
                markEpoch++;
                prior.clear();
                for (int dx = -searchR; dx <= searchR; dx++) {
                    int adx = Math.abs(dx);
                    for (int dz = -searchR; dz <= searchR; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        int dist = Math.max(adx, Math.abs(dz));
                        int v = byKey.get(cx + dx, cz + dz);
                        if (v < 0) {
                            continue;
                        }
                        int cv = color[v];
                        if (cv < 0) {
                            continue;
                        }
                        if (heterogeneous && dist > ru + radii[v]) {
                            continue;
                        }
                        if (cv >= usedMark.length) {
                            usedMark = Arrays.copyOf(usedMark, Math.max(cv + 1, usedMark.length << 1));
                        }
                        usedMark[cv] = markEpoch;
                        prior.add(v);
                    }
                }
                int chosen = 0;
                while (chosen < usedMark.length && usedMark[chosen] == markEpoch) {
                    chosen++;
                }
                color[u] = chosen;
                // Each edge is seen once with an already colored neighbor. Reuse that lookup
                // to size the CSR rows, keeping the fill pass in the original coordinate order.
                for (int j = 0; j < prior.size(); j++) {
                    int v = prior.getInt(j);
                    if (chosen < color[v]) {
                        outCount[u]++;
                        inDeg[v]++;
                    } else {
                        outCount[v]++;
                        inDeg[u]++;
                    }
                }
            }

            int[] edgeHead = new int[n + 1];
            for (int i = 0; i < n; i++) {
                edgeHead[i + 1] = edgeHead[i] + outCount[i];
            }
            int[] edgeTo = new int[edgeHead[n]];
            for (int u = 0; u < n; u++) {
                int searchR = heterogeneous ? (radii[u] + maxShardRadius) : uniformExclusionRadius;
                if (searchR <= 0) {
                    continue;
                }
                long ck = chunkKeys[u];
                int cx = (int) ck;
                int cz = (int) (ck >>> 32);
                int ru = heterogeneous ? radii[u] : 0;
                int cu = color[u];
                int cursor = edgeHead[u];
                for (int dx = -searchR; dx <= searchR; dx++) {
                    int adx = Math.abs(dx);
                    for (int dz = -searchR; dz <= searchR; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        int dist = Math.max(adx, Math.abs(dz));
                        int v = byKey.get(cx + dx, cz + dz);
                        if (v >= 0 && cu < color[v] && (!heterogeneous || dist <= ru + radii[v])) {
                            edgeTo[cursor++] = v;
                        }
                    }
                }
            }
            int roots = 0;
            for (int i = 0; i < n; i++) {
                if (inDeg[i] == 0) {
                    roots++;
                }
            }
            int[] initialReady = new int[roots];
            int rp = 0;
            for (int oi = 0; oi < n; oi++) {
                int u = order[oi];
                if (inDeg[u] == 0) {
                    initialReady[rp++] = u;
                }
            }
            return new Graph(n, inDeg, edgeHead, edgeTo, initialReady);
        }

        private static Graph buildIntervalGraph(long[] keys, int[] weights, int[] radii, int radius) {
            int n = keys.length;
            int[] minX = new int[n];
            int[] maxX = new int[n];
            int[] minZ = new int[n];
            int[] maxZ = new int[n];
            for (int i = 0; i < n; i++) {
                // Uniform exclusion uses a one-sided interval of width radius. Heterogeneous
                // exclusion compares the sum of the two write radii around their centers.
                int left = radii == null ? 0 : radii[i];
                int right = radii == null ? radius : radii[i];
                int x = (int) keys[i];
                int z = (int) (keys[i] >>> 32);
                // Clip only outside the coordinate domain. An overlap between two intervals
                // centered in the domain always has at least one point inside the domain.
                minX[i] = (int) Math.max(Integer.MIN_VALUE, (long) x - left);
                maxX[i] = (int) Math.min(Integer.MAX_VALUE, (long) x + right);
                minZ[i] = (int) Math.max(Integer.MIN_VALUE, (long) z - left);
                maxZ[i] = (int) Math.min(Integer.MAX_VALUE, (long) z + right);
            }
            return buildBoundingBoxConflictGraph(minX, maxX, minZ, maxZ, weights);
        }

        /** Builds an exact axis-aligned bounding-box conflict DAG for heterogeneous single-chunk
         * and multi-chunk components. Two nodes {@code u != v} conflict iff their expanded chunk
         * rectangles {@code [minX[u]..maxX[u]] x [minZ[u]..maxZ[u]]} intersect. */
        public static Graph buildBoundingBoxConflictGraph(int[] minX, int[] maxX,
                                                          int[] minZ, int[] maxZ,
                                                          int[] weights) {
            int n = minX == null ? 0 : minX.length;
            if (n == 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            int[] order = new int[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            IntArrays.quickSort(order, (int a, int b) -> {
                int wa = weights != null ? weights[a] : 1;
                int wb = weights != null ? weights[b] : 1;
                int cmp = Integer.compare(wb, wa);
                if (cmp != 0) {
                    return cmp;
                }
                long areaA = ((long) maxX[a] - minX[a] + 1) * ((long) maxZ[a] - minZ[a] + 1);
                long areaB = ((long) maxX[b] - minX[b] + 1) * ((long) maxZ[b] - minZ[b] + 1);
                // Only the full 2^32 by 2^32 coordinate plane wraps to zero.
                cmp = Long.compareUnsigned(areaB - 1, areaA - 1);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(minX[a], minX[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(minZ[a], minZ[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(maxX[a], maxX[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(maxZ[a], maxZ[b]);
                return cmp != 0 ? cmp : Integer.compare(a, b);
            });

            BoxIndex index = new BoxIndex(minX, maxX, minZ, maxZ);
            int[] color = new int[n];
            Arrays.fill(color, -1);
            int[] used = new int[n];
            int[] inDegree = new int[n];
            IntArrayList[] outgoing = new IntArrayList[n];
            IntArrayList prior = new IntArrayList();
            for (int u : order) {
                prior.clear();
                index.collect(u, color, prior);
                for (int j = 0; j < prior.size(); j++) {
                    used[color[prior.getInt(j)]] = u + 1;
                }
                int chosen = 0;
                while (used[chosen] == u + 1) chosen++;
                color[u] = chosen;
                for (int j = 0; j < prior.size(); j++) {
                    int v = prior.getInt(j);
                    int from = chosen < color[v] ? u : v;
                    int to = from == u ? v : u;
                    if (outgoing[from] == null) outgoing[from] = new IntArrayList(4);
                    outgoing[from].add(to);
                    inDegree[to]++;
                }
            }

            int[] head = new int[n + 1];
            int roots = 0;
            for (int u = 0; u < n; u++) {
                head[u + 1] = head[u] + (outgoing[u] == null ? 0 : outgoing[u].size());
                if (inDegree[u] == 0) roots++;
            }
            int[] targets = new int[head[n]];
            int[] ready = new int[roots];
            int next = 0;
            for (int u = 0; u < n; u++) {
                if (inDegree[u] == 0) ready[next++] = u;
                IntArrayList row = outgoing[u];
                if (row == null) continue;
                // Preserve the cell walk's first intersection (x, z), then insertion order.
                int x = minX[u], z = minZ[u];
                if (row.size() > 1) {
                    IntArrays.quickSort(row.elements(), 0, row.size(), (a, b) -> {
                        int cmp = Integer.compare(Math.max(x, minX[a]), Math.max(x, minX[b]));
                        if (cmp == 0) cmp = Integer.compare(Math.max(z, minZ[a]), Math.max(z, minZ[b]));
                        return cmp != 0 ? cmp : Integer.compare(a, b);
                    });
                }
                row.getElements(0, targets, head[u], row.size());
            }
            return new Graph(n, inDegree, head, targets, ready, null, true);
        }

        /** Builds an exact 3D axis-aligned bounding-box conflict DAG across (chunkX, chunkZ, sectionY).
         * Two nodes {@code u != v} receive a deterministic directed conflict edge iff their 3D boxes
         * intersect on all three axes, enabling vertically disjoint sections of the same chunk to run
         * concurrently across workers. */
        public static Graph build3DBoundingBoxConflictGraph(int[] minX, int[] maxX,
                                                            int[] minZ, int[] maxZ,
                                                            int[] minY, int[] maxY,
                                                            int[] weights) {
            int n = minX == null ? 0 : minX.length;
            if (n == 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            if (minY == null || maxY == null) {
                return buildBoundingBoxConflictGraph(minX, maxX, minZ, maxZ, weights);
            }
            int[] order = new int[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            IntArrays.quickSort(order, (int a, int b) -> {
                int wa = weights != null ? weights[a] : 1;
                int wb = weights != null ? weights[b] : 1;
                int cmp = Integer.compare(wb, wa);
                if (cmp != 0) {
                    return cmp;
                }
                long areaA = ((long) maxX[a] - minX[a] + 1) * ((long) maxZ[a] - minZ[a] + 1);
                long areaB = ((long) maxX[b] - minX[b] + 1) * ((long) maxZ[b] - minZ[b] + 1);
                cmp = Long.compareUnsigned(areaB - 1, areaA - 1);
                if (cmp != 0) {
                    return cmp;
                }
                long hA = (long) maxY[a] - minY[a] + 1;
                long hB = (long) maxY[b] - minY[b] + 1;
                cmp = Long.compareUnsigned(hB - 1, hA - 1);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(minX[a], minX[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(minZ[a], minZ[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(minY[a], minY[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(maxX[a], maxX[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(maxZ[a], maxZ[b]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(maxY[a], maxY[b]);
                return cmp != 0 ? cmp : Integer.compare(a, b);
            });

            BoxIndex index = new BoxIndex(minX, maxX, minZ, maxZ);
            int[] color = new int[n];
            Arrays.fill(color, -1);
            int[] used = new int[n];
            int[] inDegree = new int[n];
            IntArrayList[] outgoing = new IntArrayList[n];
            IntArrayList prior = new IntArrayList();
            for (int u : order) {
                prior.clear();
                index.collect3D(u, color, minY, maxY, prior);
                for (int j = 0; j < prior.size(); j++) {
                    used[color[prior.getInt(j)]] = u + 1;
                }
                int chosen = 0;
                while (used[chosen] == u + 1) chosen++;
                color[u] = chosen;
                for (int j = 0; j < prior.size(); j++) {
                    int v = prior.getInt(j);
                    int from = chosen < color[v] ? u : v;
                    int to = from == u ? v : u;
                    if (outgoing[from] == null) outgoing[from] = new IntArrayList(4);
                    outgoing[from].add(to);
                    inDegree[to]++;
                }
            }

            int[] head = new int[n + 1];
            int roots = 0;
            for (int u = 0; u < n; u++) {
                head[u + 1] = head[u] + (outgoing[u] == null ? 0 : outgoing[u].size());
                if (inDegree[u] == 0) roots++;
            }
            int[] targets = new int[head[n]];
            int[] ready = new int[roots];
            int next = 0;
            for (int u = 0; u < n; u++) {
                if (inDegree[u] == 0) ready[next++] = u;
                IntArrayList row = outgoing[u];
                if (row == null) continue;
                int x = minX[u], z = minZ[u], y = minY[u];
                if (row.size() > 1) {
                    IntArrays.quickSort(row.elements(), 0, row.size(), (a, b) -> {
                        int cmp = Integer.compare(Math.max(x, minX[a]), Math.max(x, minX[b]));
                        if (cmp == 0) cmp = Integer.compare(Math.max(z, minZ[a]), Math.max(z, minZ[b]));
                        if (cmp == 0) cmp = Integer.compare(Math.max(y, minY[a]), Math.max(y, minY[b]));
                        return cmp != 0 ? cmp : Integer.compare(a, b);
                    });
                }
                row.getElements(0, targets, head[u], row.size());
            }
            return new Graph(n, inDegree, head, targets, ready, null, true);
        }

        // A box occupies one leaf regardless of its area. Small islands only need a leaf scan.
        private static final class BoxIndex {
            private static final int LEAF_SIZE = 16;
            private final int[] minX, maxX, minZ, maxZ, ids, bounds;

            BoxIndex(int[] minX, int[] maxX, int[] minZ, int[] maxZ) {
                this.minX = minX;
                this.maxX = maxX;
                this.minZ = minZ;
                this.maxZ = maxZ;
                int n = minX.length;
                ids = new int[n];
                for (int i = 0; i < n; i++) ids[i] = i;
                int leaves = n <= LEAF_SIZE ? 0 : Integer.highestOneBit((n - 1) / LEAF_SIZE) << 1;
                bounds = new int[8 * leaves];
                if (leaves > 0) partition(1, 0, n);
            }

            private void partition(int node, int start, int end) {
                int a = Integer.MAX_VALUE, b = Integer.MIN_VALUE;
                int c = Integer.MAX_VALUE, d = Integer.MIN_VALUE;
                for (int i = start; i < end; i++) {
                    int id = ids[i];
                    a = Math.min(a, minX[id]);
                    b = Math.max(b, maxX[id]);
                    c = Math.min(c, minZ[id]);
                    d = Math.max(d, maxZ[id]);
                }
                int p = node * 4;
                bounds[p] = a;
                bounds[p + 1] = b;
                bounds[p + 2] = c;
                bounds[p + 3] = d;
                if (end - start <= LEAF_SIZE) return;
                boolean splitX = (long) b - a >= (long) d - c;
                int[] low = splitX ? minX : minZ, high = splitX ? maxX : maxZ;
                IntArrays.quickSort(ids, start, end, (i, j) ->
                    Long.compare((long) low[i] + high[i], (long) low[j] + high[j]));
                int mid = (start + end) >>> 1;
                partition(node * 2, start, mid);
                partition(node * 2 + 1, mid, end);
            }

            void collect(int u, int[] color, IntArrayList prior) {
                collect(u, color, prior, 1, 0, ids.length);
            }

            void collect3D(int u, int[] color, int[] minY, int[] maxY, IntArrayList prior) {
                collect3D(u, color, minY, maxY, prior, 1, 0, ids.length);
            }

            private void collect3D(int u, int[] color, int[] minY, int[] maxY, IntArrayList prior,
                                   int node, int start, int end) {
                if (node != 1) {
                    int p = node * 4;
                    if (bounds[p] > maxX[u] || bounds[p + 1] < minX[u]
                            || bounds[p + 2] > maxZ[u] || bounds[p + 3] < minZ[u]) return;
                }
                if (end - start <= LEAF_SIZE) {
                    int uMinY = minY[u], uMaxY = maxY[u];
                    for (int i = start; i < end; i++) {
                        int v = ids[i];
                        if (color[v] >= 0 && minX[v] <= maxX[u] && maxX[v] >= minX[u]
                                && minZ[v] <= maxZ[u] && maxZ[v] >= minZ[u]
                                && minY[v] <= uMaxY && maxY[v] >= uMinY) prior.add(v);
                    }
                } else {
                    int mid = (start + end) >>> 1;
                    collect3D(u, color, minY, maxY, prior, node * 2, start, mid);
                    collect3D(u, color, minY, maxY, prior, node * 2 + 1, mid, end);
                }
            }

            private void collect(int u, int[] color, IntArrayList prior, int node, int start, int end) {
                if (node != 1) {
                    int p = node * 4;
                    if (bounds[p] > maxX[u] || bounds[p + 1] < minX[u]
                            || bounds[p + 2] > maxZ[u] || bounds[p + 3] < minZ[u]) return;
                }
                if (end - start <= LEAF_SIZE) {
                    for (int i = start; i < end; i++) {
                        int v = ids[i];
                        if (color[v] >= 0 && minX[v] <= maxX[u] && maxX[v] >= minX[u]
                                && minZ[v] <= maxZ[u] && maxZ[v] >= minZ[u]) prior.add(v);
                    }
                } else {
                    int mid = (start + end) >>> 1;
                    collect(u, color, prior, node * 2, start, mid);
                    collect(u, color, prior, node * 2 + 1, mid, end);
                }
            }
        }

        /** Returns true when a directed dependency edge exists from {@code u} to {@code v}. */
        public boolean hasEdge(int u, int v) {
            if (u < 0 || u >= nodeCount || v < 0 || v >= nodeCount) {
                return false;
            }
            for (int e = edgeHead[u], end = edgeHead[u + 1]; e < end; e++) {
                if (edgeTo[e] == v) {
                    return true;
                }
            }
            return false;
        }

        /** Builds a general CSR graph from explicit directed edges {@code from[k] -> to[k]}. */
        public static Graph build(int nodeCount, int[] from, int[] to, int edgeCount) {
            return buildWithGates(nodeCount, from, to, edgeCount, null);
        }

        /** Builds a general CSR graph where each node listed in {@code gateNodes} starts held at
         * one additional in-degree until explicitly opened via {@link Execution#releaseGate(int)}. */
        public static Graph buildWithGates(int nodeCount, int[] from, int[] to, int edgeCount,
                                           int[] gateNodes) {
            return buildWithBarriers(nodeCount, from, to, edgeCount, gateNodes, 0, 0);
        }

        /** Builds a graph whose node count includes the contiguous join range.
         *
         * <p>Joins propagate dependencies without a callback, lane acquisition or external permit.
         */
        public static Graph buildWithBarriers(int nodeCount, int[] from, int[] to, int edgeCount,
                                               int[] gateNodes, int firstJoin, int joins) {
            if (joins < 0 || (joins > 0 && (firstJoin < 0 || firstJoin > nodeCount - joins))) {
                throw new IllegalArgumentException("invalid join range");
            }
            if (nodeCount <= 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            int[] outCount = new int[nodeCount];
            int[] inDeg = new int[nodeCount];
            for (int e = 0; e < edgeCount; e++) {
                outCount[from[e]]++;
                inDeg[to[e]]++;
            }
            int[] held = null;
            if (gateNodes != null && gateNodes.length != 0) {
                for (int i = 0; i < gateNodes.length; i++) {
                    int g = gateNodes[i];
                    if (g >= 0 && g < nodeCount && (held == null || held[g] == 0)) {
                        if (held == null) {
                            held = new int[nodeCount];
                        }
                        held[g] = 1;
                        inDeg[g]++;
                    }
                }
            }
            if (joins > 0) {
                if (held == null) held = new int[nodeCount];
                for (int j = firstJoin; j < firstJoin + joins; j++) {
                    if (held[j] != 0 || inDeg[j] == 0) {
                        throw new IllegalArgumentException("join requires predecessors and no external permit");
                    }
                    held[j] = 2;
                }
            }
            int[] edgeHead = new int[nodeCount + 1];
            for (int i = 0; i < nodeCount; i++) {
                edgeHead[i + 1] = edgeHead[i] + outCount[i];
            }
            int[] edgeTo = new int[edgeCount];
            int[] cursor = Arrays.copyOf(edgeHead, nodeCount);
            for (int e = 0; e < edgeCount; e++) {
                edgeTo[cursor[from[e]]++] = to[e];
            }
            int roots = 0;
            for (int i = 0; i < nodeCount; i++) {
                if (inDeg[i] == 0) {
                    roots++;
                }
            }
            int[] initialReady = new int[roots];
            int rp = 0;
            for (int i = 0; i < nodeCount; i++) {
                if (inDeg[i] == 0) {
                    initialReady[rp++] = i;
                }
            }
            return new Graph(nodeCount, inDeg, edgeHead, edgeTo, initialReady, held, true);
        }
    }

    /** Live handle for an asynchronously executing {@link Graph}. */
    public static final class Execution {
        private final WorkerPool pool;
        private final Graph graph;
        private final IntConsumer runner;
        private final LaneGate laneGate;
        private final int maxWorkers;
        private final int[] inDegree;
        // A plain chain needs only one slot. In that case readyBuf is null,
        // readyRead stays zero and readyWrite holds node + 1, or zero when empty.
        private final int[] readyBuf;
        private final boolean fixedRoots;
        // Place hot cursors away from the array header and each other.
        // Each range stays accessible to peers down to its last root.
        private static final int STRIDE = 32;
        private static final int CURSOR = STRIDE / 2;
        private final int[] rootRanges;
        private final int finalNode;
        private final AtomicInteger readyWrite = new AtomicInteger();
        private final AtomicInteger readyRead = new AtomicInteger();
        private final AtomicInteger remaining;
        private final AtomicInteger activeWorkers = new AtomicInteger();
        private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        private final AtomicReference<Thread> waiter = new AtomicReference<>();
        // 0 is an ordinary node, 1 is held, 2 has consumed the external permit.
        private final int[] gateNodes;
        private final Runnable onAllNodesComplete;
        private final AtomicBoolean completionHookRan = new AtomicBoolean();
        private volatile boolean done;
        private volatile CompletableFuture<Void> completion;
        private volatile boolean cancelledUnstarted;

        private Execution(WorkerPool pool, Graph graph, IntConsumer runner, LaneGate laneGate, int maxWorkers,
                          int[] gateIds, Runnable onAllNodesComplete) {
            this.pool = pool;
            this.graph = graph;
            this.runner = runner;
            this.laneGate = laneGate;
            this.maxWorkers = pool == null ? 1 : Math.max(1, Math.min(maxWorkers, pool.alive()));
            this.onAllNodesComplete = onAllNodesComplete;
            int n = graph.nodeCount;
            // With no incoming edges, gates or lane callbacks the entire ready list
            // is immutable. Each execution owns only its cursor and completion count.
            boolean plain = laneGate == null && gateIds == null && graph.heldGates == null;
            this.finalNode = plain ? graph.finalNode : EMPTY_SLOT;
            this.fixedRoots = plain && graph.initialReady.length == n;
            this.inDegree = graph.isForest() || finalNode >= 0 ? null : Arrays.copyOf(graph.initialInDegree, n);
            if (fixedRoots || finalNode >= 0) {
                this.readyBuf = graph.initialReady;
            } else if (plain && graph.singlePath) {
                this.readyBuf = null;
            } else {
                this.readyBuf = new int[n];
                Arrays.fill(this.readyBuf, EMPTY_SLOT);
            }
            // Preserve the priority order of weighted spatial graphs and avoid
            // extra storage for small waves or a single worker.
            int ranges = graph.indexedRoots && (fixedRoots || finalNode >= 0)
                ? Math.min(32, Math.min(this.maxWorkers, graph.rootCount() / 256)) : 0;
            rootRanges = ranges > 1 ? new int[ranges * STRIDE] : null;
            if (rootRanges != null) {
                for (int i = 0; i < ranges; i++) {
                    int start = (int) ((long) readyBuf.length * i / ranges);
                    int end = (int) ((long) readyBuf.length * (i + 1) / ranges);
                    rootRanges[CURSOR + i * STRIDE] = start;
                    rootRanges[CURSOR + i * STRIDE + 1] = end;
                    rootRanges[CURSOR + i * STRIDE + 2] = end - start;
                }
            }
            this.remaining = new AtomicInteger(n);
            int[] gates = graph.heldGates == null ? null : graph.heldGates.clone();
            // The graph owns the external permits. Older launch callers can also mark ordinary
            // nodes as no-op barriers, but these markers must never consume a real dependency.
            if (gateIds != null) {
                for (int id : gateIds) {
                    if (id >= 0 && id < n) {
                        if (gates == null) {
                            gates = new int[n];
                        }
                        if (gates[id] == 0) {
                            gates[id] = 2;
                        }
                    }
                }
            }
            this.gateNodes = gates;
            this.done = n == 0;
        }

        /** Releases a held gate node (idempotent), immediately unlocking downstream successors whose
         * in-degree reaches zero and waking workers in a single batch. */
        public void releaseGate(int gateNodeId) {
            if (done || gateNodes == null || gateNodeId < 0 || gateNodeId >= graph.nodeCount
                    || !INT_ARRAY.compareAndSet(gateNodes, gateNodeId, 1, 2)) {
                return;
            }
            if (((int) INT_ARRAY.getAndAdd(inDegree, gateNodeId, -1)) == 1) {
                releaseSuccessorsAndFinish(gateNodeId, false);
            }
        }

        /**
         * Cancels all unstarted nodes so {@link #await} drains only nodes already launched.
         *
         * <p>The graph owns its gates even when the caller supplies a partial list.
         */
        public void cancelUnstartedAndReleaseGates(int... gateNodeIds) {
            cancelledUnstarted = true;
            if (gateNodes != null) {
                for (int i = 0; i < gateNodes.length; i++) {
                    if ((int) INT_ARRAY.getAcquire(gateNodes, i) == 1) {
                        releaseGate(i);
                    }
                }
            }
        }

        void start() {
            if (done) {
                if (onAllNodesComplete != null && !cancelledUnstarted
                        && completionHookRan.compareAndSet(false, true)) {
                    try {
                        onAllNodesComplete.run();
                    } catch (Throwable failure) {
                        firstFailure.compareAndSet(null, failure);
                    }
                }
                return;
            }
            if (pool != null && !pool.accepting()) {
                // Nothing has been published. No callback can consume a gate or a root.
                cancelledUnstarted = true;
                firstFailure.set(new java.util.concurrent.CancellationException("worker pool shut down"));
                remaining.set(0);
                done = true;
                return;
            }
            int[] roots = graph.initialReady;
            if (laneGate == null) {
                // No lane callback can publish a successor before the first drainer starts.
                if (readyBuf == null) {
                    enqueueReady(roots[0]);
                } else {
                    if (readyBuf != roots) System.arraycopy(roots, 0, readyBuf, 0, roots.length);
                    readyWrite.set(roots.length);
                }
                spawnWorkersUpTo(Math.min(roots.length, maxWorkers));
                cancelIfUnstaffed();
                return;
            }
            int pushed = 0;
            for (int i = 0; i < roots.length; i++) {
                if (!offerToLane(roots[i])) {
                    enqueueReady(roots[i]);
                    pushed++;
                }
            }
            if (pushed > 0) {
                spawnWorkersUpTo(Math.min(pushed, maxWorkers));
            }
            cancelIfUnstaffed();
        }

        // Shutdown can close admission between the initial check and root publication.
        private void cancelIfUnstaffed() {
            if (pool != null && !pool.accepting() && activeWorkers.get() == 0 && !done) {
                cancelOnShutdown();
                drainAbandonedNodes();
            }
        }

        /** Returns true once every node in the DAG has finished. */
        public boolean isDone() {
            return done;
        }

        /** Returns an independent notification of node and completion-hook termination. */
        public CompletableFuture<Void> future() {
            CompletableFuture<Void> signal = completion;
            if (signal == null) {
                synchronized (this) {
                    signal = completion;
                    if (signal == null) {
                        completion = signal = new CompletableFuture<>();
                    }
                }
                // Registration and completion may race. Each publishes before checking the other.
                if (done) {
                    signalCompletion(signal);
                }
            }
            return signal.copy();
        }

        private void signalCompletion(CompletableFuture<Void> signal) {
            Throwable cause = firstFailure.get();
            if (cause == null) {
                signal.complete(null);
            } else {
                signal.completeExceptionally(cause);
            }
        }

        /** Steals and executes at most one ready node on the calling thread, releasing its
         * successors back into the ready queue so the host remains responsive to pumps. */
        public boolean tryStealOne() {
            if (done) {
                return false;
            }
            int node = pollReady();
            if (node < 0) {
                return false;
            }
            runNodeAndRelease(node, false);
            return true;
        }

        /** Drains ready work directly on the calling worker until no work remains, then awaits
         * completion cooperatively if another worker is still finishing the last node. */
        public void participateAndAwait(boolean deferLifecycle) {
            if (done) {
                rethrowIfFailed();
                return;
            }
            if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
                drainReadyLoop(false);
            }
            await(deferLifecycle, true);
        }

        /** Awaits DAG completion cooperatively via {@link CooperativeWait}. */
        public void await(boolean deferLifecycle, boolean allowHostSteal) {
            await(deferLifecycle, allowHostSteal, null);
        }

        /** Awaits DAG completion cooperatively, invoking {@code secondaryStealer} when no ready node
         * remains in this DAG so the host thread can advance independent pre-launched work instead of parking. */
        public void await(boolean deferLifecycle, boolean allowHostSteal,
                          java.util.function.BooleanSupplier secondaryStealer) {
            if (!done) {
                Thread self = Thread.currentThread();
                waiter.set(self);
                try {
                    if (!done) {
                        // A scheduled drainer can be stuck behind this very waiter.
                        // Workers may help their own pool even if the host cannot.
                        boolean ownWorker = self instanceof WorkerPool.PrtsWorkerThread worker
                            && worker.ownerPool == pool;
                        boolean effectiveHostSteal = allowHostSteal
                            && (!CooperativeWait.isPrimaryHostThread()
                                || WorkerPool.hostStealParallelWorkEnabled()
                                || pool == null || !pool.accepting() || pool.count() <= 0);
                        java.util.function.BooleanSupplier primaryStealer = ownWorker || effectiveHostSteal
                            ? this::tryStealOne
                            : () -> activeWorkers.get() == 0 && tryStealOne();
                        java.util.function.BooleanSupplier stealer = secondaryStealer == null
                            ? primaryStealer
                            : () -> primaryStealer.getAsBoolean() || secondaryStealer.getAsBoolean();
                        CooperativeWait.awaitCondition(() -> done, stealer, deferLifecycle);
                    }
                } finally {
                    waiter.compareAndSet(self, null);
                }
            }
            rethrowIfFailed();
        }

        private void rethrowIfFailed() {
            Throwable failure = firstFailure.get();
            if (failure != null) {
                if (failure instanceof RuntimeException re) {
                    throw re;
                }
                if (failure instanceof Error err) {
                    throw err;
                }
                throw new RuntimeException(failure);
            }
        }

        private final class GatedNode implements WorkerPool.DropAware {
            private final int id;
            private final AtomicBoolean claimed = new AtomicBoolean();

            GatedNode(int id) {
                this.id = id;
            }

            @Override
            public void run() {
                if (claimed.compareAndSet(false, true)) {
                    runNodeAndRelease(id, false);
                    // A full pool can refuse every drainer while this lane still
                    // occupies the last slot. Reserve a replacement before returning.
                    if (pool != null && readyRead.get() < readyWrite.get()
                            && activeWorkers.get() == 0 && !pool.handOffOnReturn(drainer, activeWorkers)) {
                        cancelIfUnstaffed();
                    }
                }
            }

            @Override
            public void dropped() {
                if (claimed.compareAndSet(false, true)) {
                    cancelOnShutdown();
                    releaseSuccessorsAndFinish(id, false);
                }
            }
        }

        private boolean offerToLane(int nodeId) {
            if (laneGate == null || cancelledUnstarted || (gateNodes != null && gateNodes[nodeId] != 0)) {
                return false;
            }
            GatedNode body = null;
            try {
                if (!laneGate.isGatedNode(nodeId)) {
                    return false;
                }
                body = new GatedNode(nodeId);
                if (laneGate.tryGate(pool, nodeId, body)) {
                    return true;
                }
            } catch (Throwable failure) {
                firstFailure.compareAndSet(null, failure);
                cancelUnstartedAndReleaseGates();
            }
            // A failed submitter may already have passed its callback to another thread.
            // Transfer ownership back to the ready queue only if the callback has not run.
            return body != null && !body.claimed.compareAndSet(false, true);
        }

        private void enqueueReady(int nodeId) {
            if (readyBuf == null) {
                readyWrite.set(nodeId + 1);
                return;
            }
            int slot = readyWrite.getAndIncrement();
            INT_ARRAY.setRelease(readyBuf, slot, nodeId);
        }

        private int pollReady() {
            if (readyBuf == null) return readyWrite.getAndSet(0) - 1;
            if (rootRanges != null && readyRead.get() < readyBuf.length) {
                for (int i = CURSOR; i < rootRanges.length; i += STRIDE) {
                    int node = claimRoot(i);
                    if (node >= 0) return node;
                }
                return EMPTY_SLOT;
            }
            if (fixedRoots && maxWorkers > 1) {
                if (readyRead.get() >= readyBuf.length) return EMPTY_SLOT;
                int slot = readyRead.getAndIncrement();
                return slot < readyBuf.length ? readyBuf[slot] : EMPTY_SLOT;
            }
            while (true) {
                int r = readyRead.get();
                if (r >= readyWrite.get()) {
                    return EMPTY_SLOT;
                }
                int val = r == readyBuf.length ? finalNode : (int) INT_ARRAY.getAcquire(readyBuf, r);
                if (val == EMPTY_SLOT) {
                    Thread.onSpinWait();
                    continue;
                }
                if (readyRead.compareAndSet(r, r + 1)) {
                    return val;
                }
            }
        }

        private void cancelOnShutdown() {
            if (done || cancelledUnstarted) {
                return;
            }
            firstFailure.compareAndSet(null, new java.util.concurrent.CancellationException("worker pool shut down"));
            cancelUnstartedAndReleaseGates();
        }

        private final WorkerPool.SlicedTask drainer = new WorkerPool.SlicedTask() {
            @Override
            public boolean runSlice() {
                return workerLoop();
            }

            @Override
            public void dropped() {
                activeWorkers.decrementAndGet();
                // A stolen last root leaves an empty drainer. Only abandoned ready work needs cancellation.
                drainAbandonedNodes();
            }
        };

        private void drainAbandonedNodes() {
            int node = pollReady();
            if (node < 0) {
                return;
            }
            cancelOnShutdown();
            while (node >= 0) {
                node = runNodeAndRelease(node, true);
            }
            drainReadyLoop(false);
        }

        private void spawnWorkersUpTo(int desired) {
            if (desired <= 0 || pool == null || !pool.accepting()) {
                return;
            }
            int count;
            int cur;
            do {
                cur = activeWorkers.get();
                count = Math.min(desired, maxWorkers - cur);
                if (count <= 0) {
                    return;
                }
            } while (!activeWorkers.compareAndSet(cur, cur + count));
            int submitted = pool.submitFastFanout(count, drainer);
            if (submitted < count) {
                int left = activeWorkers.addAndGet(submitted - count);
                // A callback can own the last permit while launching a child
                // graph or opening a gate. Transfer it after the callback returns.
                if (left == 0 && readyRead.get() < readyWrite.get()) {
                    pool.handOffOnReturn(drainer, activeWorkers);
                }
            }
        }

        private boolean workerLoop() {
            try {
                while (!done) {
                    // A queued continuation still owns this active-worker slot.
                    if (drainReadyLoop(true)) return true;
                    activeWorkers.decrementAndGet();
                    if (!done && readyRead.get() < readyWrite.get()) {
                        boolean reacquired = false;
                        while (!done && readyRead.get() < readyWrite.get()) {
                            int cur = activeWorkers.get();
                            if (cur >= maxWorkers) {
                                break;
                            }
                            if (activeWorkers.compareAndSet(cur, cur + 1)) {
                                reacquired = true;
                                break;
                            }
                        }
                        if (reacquired) {
                            continue;
                        }
                    }
                    return false;
                }
                activeWorkers.decrementAndGet();
            } catch (Throwable unexpected) {
                activeWorkers.decrementAndGet();
                firstFailure.compareAndSet(null, unexpected);
                finishNodes(remaining.get());
            }
            return false;
        }

        private boolean drainReadyLoop(boolean allowYield) {
            // Keep the single-worker path in the same loop as inline chains.
            // Only parallel consumers benefit from the dedicated root cursor.
            if (rootRanges != null && readyRead.get() < readyBuf.length) return drainRanges(allowYield);
            if (fixedRoots && maxWorkers > 1) return drainRoots(allowYield);
            int finished = 0;
            int node;
            while ((node = pollReady()) >= 0) {
                while (node >= 0) {
                    runNode(node);
                    if (fixedRoots || finalNode >= 0) {
                        node = EMPTY_SLOT;
                    } else if (readyBuf == null) {
                        int edge = graph.edgeHead[node];
                        node = edge == graph.edgeHead[node + 1] ? EMPTY_SLOT : graph.edgeTo[edge];
                    } else {
                        node = publishSuccessors(node, true);
                    }
                    // Successors see their dependencies immediately. Only the terminal count
                    // is local to this drain, including nodes reached by an inline chain.
                    if (++finished % WorkerPool.DRAIN_BURST == 0 && allowYield
                            && pool.hasQueuedPriorityWork() && !cancelledUnstarted) {
                        if (node >= 0) enqueueReady(node);
                        finishNodes(remaining.addAndGet(-finished));
                        return readyRead.get() < readyWrite.get();
                    }
                }
            }
            if (finished != 0) finishNodes(remaining.addAndGet(-finished));
            return false;
        }

        private int claimRoot(int offset) {
            int end = rootRanges[offset + 1];
            if ((int) INT_ARRAY.getOpaque(rootRanges, offset) >= end) return EMPTY_SLOT;
            int slot = (int) INT_ARRAY.getAndAdd(rootRanges, offset, 1);
            if (slot >= end) return EMPTY_SLOT;
            // Count claims once per range. Actual completion is accounted
            // separately, so the leaf cannot observe in-progress root writes.
            if (slot == end - 1) readyRead.addAndGet(rootRanges[offset + 2]);
            return readyBuf[slot];
        }

        private boolean drainRanges(boolean allowYield) {
            int ranges = rootRanges.length / STRIDE;
            int first = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread worker
                ? worker.poolIndex % ranges : 0;
            int finished = 0;
            for (int i = 0; i < ranges; i++) {
                int offset = CURSOR + ((first + i) % ranges) * STRIDE;
                int node;
                while ((node = claimRoot(offset)) >= 0) {
                    runNode(node);
                    if (++finished % WorkerPool.DRAIN_BURST == 0 && allowYield
                            && pool.hasQueuedPriorityWork() && !cancelledUnstarted) {
                        finishNodes(remaining.addAndGet(-finished));
                        return readyRead.get() < readyWrite.get();
                    }
                }
            }
            if (finished != 0) finishNodes(remaining.addAndGet(-finished));
            return false;
        }

        private boolean drainRoots(boolean allowYield) {
            // Claim one root at a time so peers can steal until the last task. Only
            // completion accounting is batched, since no successor needs to be woken.
            int finished = 0;
            int slot;
            while ((slot = readyRead.getAndIncrement()) < readyBuf.length) {
                runNode(readyBuf[slot]);
                if (++finished % WorkerPool.DRAIN_BURST == 0 && allowYield
                        && pool.hasQueuedPriorityWork() && !cancelledUnstarted) break;
            }
            if (finished != 0) finishNodes(remaining.addAndGet(-finished));
            return readyRead.get() < readyBuf.length;
        }

        private void runNode(int nodeId) {
            if (!cancelledUnstarted && (gateNodes == null || gateNodes[nodeId] == 0)) {
                try {
                    runner.accept(nodeId);
                } catch (Throwable failure) {
                    firstFailure.compareAndSet(null, failure);
                }
            }
        }

        private int runNodeAndRelease(int nodeId, boolean allowInlineNext) {
            runNode(nodeId);
            return releaseSuccessorsAndFinish(nodeId, allowInlineNext);
        }

        private int releaseSuccessorsAndFinish(int nodeId, boolean allowInlineNext) {
            int nextInline = finalNode >= 0 ? EMPTY_SLOT : publishSuccessors(nodeId, allowInlineNext);
            finishNodes(remaining.decrementAndGet());
            return nextInline;
        }

        private int publishSuccessors(int nodeId, boolean allowInlineNext) {
            int nextInline = EMPTY_SLOT;
            int pushed = 0;
            int start = graph.edgeHead[nodeId];
            int end = graph.edgeHead[nodeId + 1];
            // A wide fork of single-predecessor nodes needs one reservation,
            // not a contended read-modify-write for each outgoing edge.
            if (end - start >= 8 && laneGate == null && allSingleInput(start, end)) {
                if (allowInlineNext) nextInline = graph.edgeTo[start++];
                pushed = end - start;
                int slot = readyWrite.getAndAdd(pushed);
                for (int e = start; e < end; e++) {
                    INT_ARRAY.setRelease(readyBuf, slot++, graph.edgeTo[e]);
                }
            } else {
                for (int e = start; e < end; e++) {
                    int succ = graph.edgeTo[e];
                    // The immutable initial count includes the external permit of any
                    // held gate. A sole predecessor can publish directly without an atomic RMW.
                    if (inDegree == null || graph.initialInDegree[succ] == 1
                            || (int) INT_ARRAY.getAndAdd(inDegree, succ, -1) == 1) {
                        if (offerToLane(succ)) {
                            continue;
                        }
                        if (allowInlineNext && nextInline == EMPTY_SLOT) {
                            nextInline = succ;
                        } else {
                            enqueueReady(succ);
                            pushed++;
                        }
                    }
                }
            }
            if (pushed > 0) {
                spawnWorkersUpTo(Math.min(pushed, maxWorkers));
            }
            // External gate callbacks have no worker loop to consume their newly ready successors.
            if (!allowInlineNext && pushed > 0 && pool != null && !pool.accepting()) {
                drainAbandonedNodes();
            }
            return nextInline;
        }

        private boolean allSingleInput(int start, int end) {
            if (inDegree == null) return true;
            for (int e = start; e < end; e++) {
                if (graph.initialInDegree[graph.edgeTo[e]] != 1) return false;
            }
            return true;
        }

        private void finishNodes(int left) {
            if (left == 1 && finalNode >= 0) {
                // The same atomic subtraction that accounts for the roots also
                // publishes all their writes. Only its last caller opens this slot.
                if (pool != null && !pool.accepting()) cancelOnShutdown();
                readyWrite.set(graph.nodeCount);
                if (activeWorkers.get() == 0) spawnWorkersUpTo(1);
                if (pool != null && !pool.accepting()) drainAbandonedNodes();
                return;
            }
            if (left <= 0) {
                if (onAllNodesComplete != null && !cancelledUnstarted
                        && completionHookRan.compareAndSet(false, true)) {
                    try {
                        onAllNodesComplete.run();
                    } catch (Throwable failure) {
                        firstFailure.compareAndSet(null, failure);
                    }
                }
                done = true;
                CompletableFuture<Void> signal = completion;
                if (signal != null) {
                    signalCompletion(signal);
                }
                Thread w = waiter.get();
                if (w != null) {
                    LockSupport.unpark(w);
                }
            }
        }
    }

    private FlatDagScheduler() {
    }

    /** Launches {@code graph} asynchronously on {@code pool}. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner) {
        return launchAsync(pool, graph, runner, null, pool == null ? 1 : pool.count(), null, null);
    }

    /** Launches {@code graph} asynchronously on {@code pool} with optional {@link LaneGate} and held gate nodes. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner,
                                        LaneGate laneGate, int maxWorkers, int[] gateIds) {
        return launchAsync(pool, graph, runner, laneGate, maxWorkers, gateIds, null);
    }

    /** Launches {@code graph} asynchronously with an optional completion hook executed by the final
     * worker thread strictly before publishing {@code done = true} and unparking the waiter. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner,
                                        LaneGate laneGate, int maxWorkers, int[] gateIds,
                                        Runnable onAllNodesComplete) {
        Execution exec = new Execution(pool, graph, runner, laneGate, maxWorkers, gateIds, onAllNodesComplete);
        exec.start();
        return exec;
    }

    /** Launches {@code graph} asynchronously on {@code pool} with an optional {@link LaneGate}. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner,
                                        LaneGate laneGate, int maxWorkers) {
        return launchAsync(pool, graph, runner, laneGate, maxWorkers, null, null);
    }

    /** Executes {@code graph} to completion on {@code pool}, participating on worker callers or
     * awaiting cooperatively on the primary server thread. */
    public static void execute(WorkerPool pool, Graph graph, IntConsumer runner,
                               boolean deferLifecycle, boolean allowHostSteal) {
        if (graph == null || graph.nodeCount == 0) {
            return;
        }
        if (graph.heldGates != null) {
            for (int marker : graph.heldGates) {
                if (marker == 1) {
                    throw new IllegalArgumentException("Held gates require launchAsync and explicit release");
                }
            }
        }
        if (pool == null || !pool.accepting() || pool.count() <= 1 || graph.nodeCount == 1) {
            runSequential(graph, runner);
            return;
        }
        int workers = Math.min(pool.count(), Math.max(1, graph.nodeCount));
        Execution exec = launchAsync(pool, graph, runner, null, workers);
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            exec.participateAndAwait(deferLifecycle);
        } else {
            exec.await(deferLifecycle, allowHostSteal);
        }
    }

    private static void runSequential(Graph graph, IntConsumer runner) {
        int n = graph.nodeCount;
        // Keep the same breadth-first order and immediate failure propagation
        // as the queue below. Internal barriers still require the general path.
        if (graph.heldGates == null && (graph.rootCount() == n || graph.finalNode >= 0)) {
            for (int root : graph.initialReady) runner.accept(root);
            if (graph.finalNode >= 0) runner.accept(graph.finalNode);
            return;
        }
        if (graph.singlePath) {
            int node = graph.initialReady[0];
            while (true) {
                runner.accept(node);
                int start = graph.edgeHead[node];
                if (start == graph.edgeHead[node + 1]) return;
                node = graph.edgeTo[start];
            }
        }
        int[] queue = Arrays.copyOf(graph.initialReady, n);
        int head = 0;
        int tail = graph.rootCount();
        if (graph.isForest()) {
            while (head < tail) {
                int node = queue[head++];
                runner.accept(node);
                int start = graph.edgeHead[node];
                int count = graph.edgeHead[node + 1] - start;
                if (count != 0) {
                    System.arraycopy(graph.edgeTo, start, queue, tail, count);
                    tail += count;
                }
            }
            return;
        }
        int[] inDeg = graph.initialInDegree.clone();
        while (head < tail) {
            int u = queue[head++];
            if (graph.heldGates == null || graph.heldGates[u] == 0) runner.accept(u);
            for (int e = graph.edgeHead[u], end = graph.edgeHead[u + 1]; e < end; e++) {
                int v = graph.edgeTo[e];
                if (--inDeg[v] == 0) {
                    queue[tail++] = v;
                }
            }
        }
    }
}
