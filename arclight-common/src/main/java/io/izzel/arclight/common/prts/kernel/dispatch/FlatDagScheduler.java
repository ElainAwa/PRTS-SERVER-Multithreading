/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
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
    }

    /** Immutable CSR representation of a static acyclic task graph. */
    public static final class Graph {
        final int nodeCount;
        final int[] initialInDegree;
        final int[] edgeHead;
        final int[] edgeTo;
        final int[] initialReady;

        Graph(int nodeCount, int[] initialInDegree, int[] edgeHead, int[] edgeTo, int[] initialReady) {
            this.nodeCount = nodeCount;
            this.initialInDegree = initialInDegree;
            this.edgeHead = edgeHead;
            this.edgeTo = edgeTo;
            this.initialReady = initialReady;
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
            return initialReady;
        }

        /** Builds a strictly acyclic chunk-neighborhood mutual-exclusion DAG over {@code chunkKeys}.
         * Every pair of chunks within Chebyshev distance {@code exclusionRadius} receives a directed
         * edge ordered by descending {@code weights} (ties broken deterministically by chunk key).
         * With {@code exclusionRadius == 2}, any two chunks running concurrently satisfy
         * {@code |dx| >= 3 || |dz| >= 3}, guaranteeing strictly disjoint 3x3 halos without global
         * color barriers. */
        public static Graph buildChunkNeighborhood(long[] chunkKeys, int[] weights, int exclusionRadius) {
            int n = chunkKeys == null ? 0 : chunkKeys.length;
            if (n == 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            int radius = Math.max(1, exclusionRadius);
            int stride = radius + 1;
            int colorCount = stride * stride;
            long[] colorWeight = new long[colorCount];
            int[] nodeColor = new int[n];
            for (int i = 0; i < n; i++) {
                long ck = chunkKeys[i];
                int cx = (int) ck;
                int cz = (int) (ck >>> 32);
                int c = Math.floorMod(cx, stride) * stride + Math.floorMod(cz, stride);
                nodeColor[i] = c;
                int w = weights != null ? Math.max(1, weights[i]) : 1;
                if (w > colorWeight[c]) {
                    colorWeight[c] = w;
                }
            }
            Integer[] colorOrder = new Integer[colorCount];
            for (int c = 0; c < colorCount; c++) {
                colorOrder[c] = c;
            }
            Arrays.sort(colorOrder, (a, b) -> {
                int cmp = Long.compare(colorWeight[b], colorWeight[a]);
                return cmp != 0 ? cmp : Integer.compare(a, b);
            });
            int[] colorRank = new int[colorCount];
            for (int r = 0; r < colorCount; r++) {
                colorRank[colorOrder[r]] = r;
            }
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            Arrays.sort(order, (a, b) -> {
                int cmp = Integer.compare(colorRank[nodeColor[a]], colorRank[nodeColor[b]]);
                if (cmp != 0) {
                    return cmp;
                }
                int wa = weights != null ? weights[a] : 1;
                int wb = weights != null ? weights[b] : 1;
                cmp = Integer.compare(wb, wa);
                return cmp != 0 ? cmp : Long.compare(chunkKeys[a], chunkKeys[b]);
            });
            int[] rank = new int[n];
            for (int r = 0; r < n; r++) {
                rank[order[r]] = r;
            }
            Long2IntOpenHashMap byKey = new Long2IntOpenHashMap(Math.max(16, n * 2));
            byKey.defaultReturnValue(-1);
            for (int i = 0; i < n; i++) {
                byKey.put(chunkKeys[i], i);
            }
            int[] outCount = new int[n];
            int[] inDeg = new int[n];
            int totalEdges = 0;
            for (int u = 0; u < n; u++) {
                long ck = chunkKeys[u];
                int cx = (int) ck;
                int cz = (int) (ck >>> 32);
                int ru = rank[u];
                int deg = 0;
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        long nk = ((long) (cx + dx) & 0xFFFFFFFFL) | (((long) (cz + dz) & 0xFFFFFFFFL) << 32);
                        int v = byKey.get(nk);
                        if (v >= 0 && ru < rank[v]) {
                            deg++;
                            inDeg[v]++;
                        }
                    }
                }
                outCount[u] = deg;
                totalEdges += deg;
            }
            int[] edgeHead = new int[n + 1];
            for (int i = 0; i < n; i++) {
                edgeHead[i + 1] = edgeHead[i] + outCount[i];
            }
            int[] edgeTo = new int[totalEdges];
            int[] cursor = Arrays.copyOf(edgeHead, n);
            for (int u = 0; u < n; u++) {
                long ck = chunkKeys[u];
                int cx = (int) ck;
                int cz = (int) (ck >>> 32);
                int ru = rank[u];
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        long nk = ((long) (cx + dx) & 0xFFFFFFFFL) | (((long) (cz + dz) & 0xFFFFFFFFL) << 32);
                        int v = byKey.get(nk);
                        if (v >= 0 && ru < rank[v]) {
                            edgeTo[cursor[u]++] = v;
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
            for (int r = 0; r < n; r++) {
                int u = order[r];
                if (inDeg[u] == 0) {
                    initialReady[rp++] = u;
                }
            }
            return new Graph(n, inDeg, edgeHead, edgeTo, initialReady);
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
         * in-degree 1 until explicitly opened via {@link Execution#releaseGate(int)}. */
        public static Graph buildWithGates(int nodeCount, int[] from, int[] to, int edgeCount,
                                           int[] gateNodes) {
            if (nodeCount <= 0) {
                return new Graph(0, new int[0], new int[1], new int[0], new int[0]);
            }
            int[] outCount = new int[nodeCount];
            int[] inDeg = new int[nodeCount];
            for (int e = 0; e < edgeCount; e++) {
                outCount[from[e]]++;
                inDeg[to[e]]++;
            }
            if (gateNodes != null) {
                for (int i = 0; i < gateNodes.length; i++) {
                    int g = gateNodes[i];
                    if (g >= 0 && g < nodeCount) {
                        inDeg[g]++;
                    }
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
            return new Graph(nodeCount, inDeg, edgeHead, edgeTo, initialReady);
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
        private final int[] readyBuf;
        private final AtomicInteger readyWrite = new AtomicInteger();
        private final AtomicInteger readyRead = new AtomicInteger();
        private final AtomicInteger remaining;
        private final AtomicInteger activeWorkers = new AtomicInteger();
        private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();
        private final AtomicReference<Thread> waiter = new AtomicReference<>();
        private final boolean[] gateNodes;
        private volatile boolean done;
        private volatile boolean cancelledUnstarted;

        Execution(WorkerPool pool, Graph graph, IntConsumer runner, LaneGate laneGate, int maxWorkers) {
            this(pool, graph, runner, laneGate, maxWorkers, null);
        }

        Execution(WorkerPool pool, Graph graph, IntConsumer runner, LaneGate laneGate, int maxWorkers,
                  int[] gateIds) {
            this.pool = pool;
            this.graph = graph;
            this.runner = runner;
            this.laneGate = laneGate;
            this.maxWorkers = Math.max(1, maxWorkers);
            int n = graph.nodeCount;
            this.inDegree = Arrays.copyOf(graph.initialInDegree, n);
            this.readyBuf = new int[n];
            Arrays.fill(this.readyBuf, EMPTY_SLOT);
            this.remaining = new AtomicInteger(n);
            if (gateIds != null && gateIds.length > 0) {
                boolean[] marks = new boolean[n];
                for (int g : gateIds) {
                    if (g >= 0 && g < n) {
                        marks[g] = true;
                    }
                }
                this.gateNodes = marks;
            } else {
                this.gateNodes = null;
            }
            this.done = n == 0;
        }

        /** Releases a held gate node (idempotent), immediately unlocking downstream successors whose
         * in-degree reaches zero and waking workers in a single batch. */
        public void releaseGate(int gateNodeId) {
            if (done || gateNodeId < 0 || gateNodeId >= graph.nodeCount) {
                return;
            }
            if (((int) INT_ARRAY.getAndAdd(inDegree, gateNodeId, -1)) == 1) {
                releaseGateBatch(gateNodeId);
            }
        }

        private void releaseGateBatch(int gateNodeId) {
            int start = graph.edgeHead[gateNodeId];
            int end = graph.edgeHead[gateNodeId + 1];
            int pushed = 0;
            for (int e = start; e < end; e++) {
                int succ = graph.edgeTo[e];
                if (((int) INT_ARRAY.getAndAdd(inDegree, succ, -1)) == 1) {
                    if (cancelledUnstarted) {
                        releaseSuccessorsAndFinish(succ, false);
                    } else if (scheduleReadyNode(succ, false)) {
                        pushed++;
                    }
                }
            }
            if (pushed > 0) {
                spawnWorkersUpTo(Math.min(pushed, maxWorkers));
            }
            int left = remaining.decrementAndGet();
            completeIfZero(left);
        }

        /** Cancels all unstarted nodes (including unreleased gates) so {@link #await} drains only
         * nodes that have already been launched. */
        public void cancelUnstartedAndReleaseGates(int... gateNodeIds) {
            cancelledUnstarted = true;
            if (gateNodeIds != null) {
                for (int g : gateNodeIds) {
                    releaseGate(g);
                }
            }
        }

        void start() {
            if (done) {
                return;
            }
            int[] roots = graph.initialReady;
            int pushed = 0;
            for (int i = 0; i < roots.length; i++) {
                if (scheduleReadyNode(roots[i], false)) {
                    pushed++;
                }
            }
            if (pushed > 0) {
                spawnWorkersUpTo(Math.min(pushed, maxWorkers));
            }
        }

        /** Returns true once every node in the DAG has finished. */
        public boolean isDone() {
            return done;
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
                drainReadyLoop();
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
                        java.util.function.BooleanSupplier primaryStealer = allowHostSteal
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

        private boolean scheduleReadyNode(int nodeId, boolean allowWake) {
            if (laneGate != null) {
                Runnable gatedBody = () -> runNodeAndRelease(nodeId, false);
                if (laneGate.tryGate(pool, nodeId, gatedBody)) {
                    return false;
                }
            }
            int slot = readyWrite.getAndIncrement();
            INT_ARRAY.setRelease(readyBuf, slot, nodeId);
            if (allowWake) {
                maybeWakeWorker();
            }
            return true;
        }

        private int pollReady() {
            while (true) {
                int r = readyRead.get();
                if (r >= readyWrite.get()) {
                    return EMPTY_SLOT;
                }
                int val = (int) INT_ARRAY.getAcquire(readyBuf, r);
                if (val == EMPTY_SLOT) {
                    Thread.onSpinWait();
                    continue;
                }
                if (readyRead.compareAndSet(r, r + 1)) {
                    return val;
                }
            }
        }

        private void maybeWakeWorker() {
            if (done || pool == null || !pool.accepting()) {
                return;
            }
            int pending = readyWrite.get() - readyRead.get();
            if (pending <= 0) {
                return;
            }
            int current = activeWorkers.get();
            if (current < maxWorkers && activeWorkers.compareAndSet(current, current + 1)) {
                if (!pool.submitFast(this::workerLoop)) {
                    activeWorkers.decrementAndGet();
                }
            }
        }

        private void spawnWorkersUpTo(int desired) {
            if (desired <= 0 || pool == null || !pool.accepting()) {
                return;
            }
            int count = 0;
            while (count < desired) {
                int cur = activeWorkers.get();
                if (cur >= maxWorkers) {
                    break;
                }
                if (activeWorkers.compareAndSet(cur, cur + 1)) {
                    count++;
                }
            }
            if (count <= 0) {
                return;
            }
            int submitted = pool.submitFastFanout(count, this::workerLoop);
            if (submitted < count) {
                activeWorkers.addAndGet(submitted - count);
            }
        }

        private void workerLoop() {
            try {
                while (!done) {
                    drainReadyLoop();
                    activeWorkers.decrementAndGet();
                    if (!done && readyRead.get() < readyWrite.get()) {
                        int cur = activeWorkers.get();
                        if (cur < maxWorkers && activeWorkers.compareAndSet(cur, cur + 1)) {
                            continue;
                        }
                    }
                    return;
                }
                activeWorkers.decrementAndGet();
            } catch (Throwable unexpected) {
                activeWorkers.decrementAndGet();
                firstFailure.compareAndSet(null, unexpected);
                completeIfZero(remaining.get());
            }
        }

        private void drainReadyLoop() {
            int node;
            while (!done && (node = pollReady()) >= 0) {
                while (node >= 0) {
                    node = runNodeAndRelease(node, true);
                }
            }
        }

        private int runNodeAndRelease(int nodeId, boolean allowInlineNext) {
            if (!cancelledUnstarted && (gateNodes == null || !gateNodes[nodeId])) {
                try {
                    runner.accept(nodeId);
                } catch (Throwable failure) {
                    firstFailure.compareAndSet(null, failure);
                }
            }
            return releaseSuccessorsAndFinish(nodeId, allowInlineNext);
        }

        private int releaseSuccessorsAndFinish(int nodeId, boolean allowInlineNext) {
            int nextInline = EMPTY_SLOT;
            int start = graph.edgeHead[nodeId];
            int end = graph.edgeHead[nodeId + 1];
            for (int e = start; e < end; e++) {
                int succ = graph.edgeTo[e];
                if (((int) INT_ARRAY.getAndAdd(inDegree, succ, -1)) == 1) {
                    if (cancelledUnstarted) {
                        releaseSuccessorsAndFinish(succ, false);
                    } else if (allowInlineNext && nextInline == EMPTY_SLOT && laneGate == null) {
                        nextInline = succ;
                    } else {
                        scheduleReadyNode(succ, true);
                    }
                }
            }
            int left = remaining.decrementAndGet();
            completeIfZero(left);
            return nextInline;
        }

        private void completeIfZero(int left) {
            if (left <= 0) {
                done = true;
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
        return launchAsync(pool, graph, runner, null, pool == null ? 1 : pool.count());
    }

    /** Launches {@code graph} asynchronously on {@code pool} with optional {@link LaneGate} and held gate nodes. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner,
                                        LaneGate laneGate, int maxWorkers, int[] gateIds) {
        Execution exec = new Execution(pool, graph, runner, laneGate, maxWorkers, gateIds);
        exec.start();
        return exec;
    }

    /** Launches {@code graph} asynchronously on {@code pool} with an optional {@link LaneGate}. */
    public static Execution launchAsync(WorkerPool pool, Graph graph, IntConsumer runner,
                                        LaneGate laneGate, int maxWorkers) {
        return launchAsync(pool, graph, runner, laneGate, maxWorkers, null);
    }

    /** Executes {@code graph} to completion on {@code pool}, participating on worker callers or
     * awaiting cooperatively on the primary server thread. */
    public static void execute(WorkerPool pool, Graph graph, IntConsumer runner,
                               boolean deferLifecycle, boolean allowHostSteal) {
        if (graph == null || graph.nodeCount == 0) {
            return;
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
        int[] inDeg = Arrays.copyOf(graph.initialInDegree, n);
        int[] queue = new int[n];
        int head = 0;
        int tail = 0;
        for (int r : graph.initialReady) {
            queue[tail++] = r;
        }
        while (head < tail) {
            int u = queue[head++];
            runner.accept(u);
            for (int e = graph.edgeHead[u], end = graph.edgeHead[u + 1]; e < end; e++) {
                int v = graph.edgeTo[e];
                if (--inDeg[v] == 0) {
                    queue[tail++] = v;
                }
            }
        }
    }
}
