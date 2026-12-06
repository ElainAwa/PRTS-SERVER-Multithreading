/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.jobs;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;

/** Freezes declarations into a graph. Every decision here is a function of the declarations alone:
 * nodes are numbered in a sorted order, the ready set is drained through a total comparator and the
 * cycle check is the count of nodes the drain could not reach, so two freezes of the same
 * declarations - in any input order - produce the same graph and the same order.
 *
 * <p>The bounded recompute is the planning side entry: it answers whether the declarations of this
 * tick still freeze to the graph the previous tick froze, and it charges every structural step it
 * takes against two explicit work budgets. A scan that proves the declarations unchanged re-stamps
 * the previous graph without rebuilding it; a changed set is rebuilt only inside the wider fallback
 * budget; a request that cannot pay for its work is refused and publishes no graph. */
public final class JobGraphBuilder {

    /** What one freeze produced. A refused freeze carries the code of the refusal and the item it
     * was refused on; no partial graph is published. */
    public record Freeze(JobGraph graph, RejectCode code, String item, int refusedDeclarations) {

        /** Whether the freeze produced a usable graph; a refused freeze answers false and carries no
         * graph. */
        public boolean ok() {
            return graph != null;
        }

        static Freeze refused(RejectCode code, String item, int refused) {
            return new Freeze(null, code, item, refused);
        }
    }

    /** The shape one bounded recompute answered with. {@link #REUSED} rebuilt nothing,
     * {@link #BOOTSTRAP} built the first graph of a planning life and {@link #FULL_FALLBACK} rebuilt
     * a graph whose declarations changed. */
    public enum RecomputeMode {
        REUSED,
        BOOTSTRAP,
        FULL_FALLBACK
    }

    /** One bounded recompute request: the previous graph (null on the first plan of a life), the
     * declarations of this tick, the freeze inputs and the two explicit work budgets. Both budgets
     * are structural work units, not wall clock: a budget of zero is a request without a budget and
     * is refused instead of being spent. */
    public record RecomputeRequest(JobGraph previous, List<JobDeclaration> declarations,
                                   long tickIndex, long planSequence, long worldSetGeneration,
                                   int queueCap, int scanBudget, int fullBudget,
                                   PlanFanout fanout) {

        public RecomputeRequest {
            declarations = List.copyOf(declarations == null ? List.of() : declarations);
            fanout = fanout == null ? PlanFanout.INLINE : fanout;
        }

        /** The in-thread request: every planning slice runs on the caller. */
        public RecomputeRequest(JobGraph previous, List<JobDeclaration> declarations,
                                long tickIndex, long planSequence, long worldSetGeneration,
                                int queueCap, int scanBudget, int fullBudget) {
            this(previous, declarations, tickIndex, planSequence, worldSetGeneration, queueCap,
                scanBudget, fullBudget, PlanFanout.INLINE);
        }
    }

    /** What one bounded recompute produced. A refusal carries the code and the item and no graph.
     * {@code scanWork} is the work the dirty scan spent, {@code fullWork} the work of a rebuild; each
     * is bounded by its own budget and zero when that phase did not run. */
    public record Recompute(JobGraph graph, RecomputeMode mode, RejectCode code, String item,
                            int scanWork, int scanBudget, int fullWork, int fullBudget,
                            int dirtyNodes) {

        /** Whether this answer produced a graph; a refused answer produced none. */
        public boolean ok() {
            return graph != null;
        }

        /** Whether the request that produced this answer carried both explicit work budgets. */
        public boolean budgeted() {
            return scanBudget > 0 && fullBudget > 0;
        }
    }

    /** Work units a dirty scan may spend per queue slot: one per previous node indexed, one per
     * declaration looked up and compared and one per declared edge compared. */
    public static final int SCAN_WORK_PER_SLOT = 8;

    /** Work units a full freeze may spend per queue slot: snapshot, validation, numbering, linking
     * and ordering each touch every declaration, node and edge once. */
    public static final int FULL_WORK_PER_SLOT = 64;

    /** The declared scan budget of one queue bound; both budgets are derived from the bound the
     * intake already refuses declarations above, so no new switch is introduced. */
    public static int scanWorkBudget(int queueCap) {
        return SCAN_WORK_PER_SLOT * Math.max(1, queueCap);
    }

    /** The declared fallback budget of one queue bound. */
    public static int fullWorkBudget(int queueCap) {
        return FULL_WORK_PER_SLOT * Math.max(1, queueCap);
    }

    private static int compareDrain(JobGraph.Node a, JobGraph.Node b) {
        int c = Integer.compare(b.priority(), a.priority());
        if (c != 0) {
            return c;
        }
        c = a.worldId() == b.worldId() ? 0 : a.worldId().compareTo(b.worldId());
        if (c != 0) {
            return c;
        }
        c = a.domainId() == b.domainId() ? 0 : a.domainId().compareTo(b.domainId());
        if (c != 0) {
            return c;
        }
        c = Integer.compare(a.level(), b.level());
        if (c != 0) {
            return c;
        }
        c = a.key().compareTo(b.key());
        if (c != 0) {
            return c;
        }
        return Long.compare(a.nodeId(), b.nodeId());
    }

    /** Total order of the drain: higher priority first, then world, domain, level, key. The node
     * number is the last term, so no two nodes compare equal. */
    private static final Comparator<JobGraph.Node> DRAIN_ORDER = Comparator
        .comparingInt(JobGraph.Node::priority).reversed()
        .thenComparing(JobGraph.Node::worldId)
        .thenComparing(JobGraph.Node::domainId)
        .thenComparingInt(JobGraph.Node::level)
        .thenComparing(JobGraph.Node::key)
        .thenComparingLong(JobGraph.Node::nodeId);

    private static final Comparator<JobDeclaration> DECLARATION_ORDER = Comparator
        .comparing(JobDeclaration::worldId)
        .thenComparing(JobDeclaration::domainId)
        .thenComparingInt(JobDeclaration::level)
        .thenComparing(JobDeclaration::key);

    private JobGraphBuilder() {
    }

    /** Freezes one tick's declarations without a caller budget and counts the start: the planning
     * period goes through {@link #recompute} instead, so this entry is the one real branch that can
     * start a full rebuild without a work budget. */
    public static Freeze freeze(List<JobDeclaration> declarations, long tickIndex, long planSequence,
                                long worldSetGeneration, int queueCap) {
        RecomputeUnbounded.noteUnbudgetedStart();
        return freeze(declarations, tickIndex, planSequence, worldSetGeneration, queueCap,
            new Work(Integer.MAX_VALUE));
    }

    /** Freezes one tick's declarations offline for a diagnostic answer: the same unbudgeted build
     * without counting it and without making the counter source covered, because a self check is not
     * a planning execution. */
    public static Freeze freezeDiagnostic(List<JobDeclaration> declarations, long tickIndex,
                                          long planSequence, long worldSetGeneration, int queueCap) {
        return freeze(declarations, tickIndex, planSequence, worldSetGeneration, queueCap,
            new Work(Integer.MAX_VALUE));
    }

    /** Answers one bounded recompute: reuses the previous graph when the declarations still freeze to
     * it, otherwise rebuilds it inside the explicit fallback budget, and refuses when it cannot pay. */
    public static Recompute recompute(RecomputeRequest request) {
        if (request == null) {
            return new Recompute(null, null, RejectCode.COUNTER_MISSING, "recompute request",
                0, 0, 0, 0, 0);
        }
        List<JobDeclaration> declarations = request.declarations();
        int scanBudget = request.scanBudget();
        int fullBudget = request.fullBudget();
        int cap = Math.max(1, request.queueCap());
        if (declarations.size() > cap) {
            return new Recompute(null, null, RejectCode.QUEUE_CAP_EXCEEDED,
                "declarations=" + declarations.size() + " cap=" + cap, 0, scanBudget, 0, fullBudget,
                0);
        }
        if (request.previous() == null) {
            return full(request, cap, scanBudget, fullBudget, RecomputeMode.BOOTSTRAP, 0,
                declarations.size());
        }
        if (scanBudget <= 0) {
            // A change cannot be told from no change without a scan: only an explicitly budgeted
            // full rebuild may answer, and a request with neither budget is refused.
            return full(request, cap, scanBudget, fullBudget, RecomputeMode.FULL_FALLBACK, 0, -1);
        }
        Work scan = new Work(scanBudget);
        int dirty = dirtyScan(request.previous(), declarations, scan);
        if (dirty < 0) {
            return full(request, cap, scanBudget, fullBudget, RecomputeMode.FULL_FALLBACK,
                scan.used(), -1);
        }
        if (dirty == 0) {
            JobGraph previous = request.previous();
            JobGraph reused = new JobGraph(request.tickIndex(), request.planSequence(),
                request.worldSetGeneration(), previous.nodes(), previous.order(), previous.ready(),
                previous.affinity(), cap, previous.splitIntents());
            return new Recompute(reused, RecomputeMode.REUSED, null, "", scan.used(), scanBudget,
                0, fullBudget, 0);
        }
        return full(request, cap, scanBudget, fullBudget, RecomputeMode.FULL_FALLBACK, scan.used(),
            dirty);
    }

    private static Recompute full(RecomputeRequest request, int cap, int scanBudget, int fullBudget,
                                  RecomputeMode mode, int scanWork, int dirty) {
        if (fullBudget <= 0) {
            return new Recompute(null, null, RejectCode.RECOMPUTE_UNBOUNDED,
                "a full recompute was asked for without a work budget", scanWork, scanBudget, 0,
                fullBudget, dirty);
        }
        RecomputeUnbounded.noteBudgetedBuild();
        Work work = new Work(fullBudget);
        Freeze freeze = freeze(request.declarations(), request.tickIndex(), request.planSequence(),
            request.worldSetGeneration(), cap, work, request.fanout());
        if (!freeze.ok()) {
            return new Recompute(null, mode, freeze.code(), freeze.item(), scanWork, scanBudget,
                work.used(), fullBudget, dirty);
        }
        return new Recompute(freeze.graph(), mode, null, "", scanWork, scanBudget, work.used(),
            fullBudget, dirty);
    }

    /** Counts the structural work of one dirty scan. Answers the number of changed nodes, or -1 when
     * the scan itself cannot finish inside its budget and the answer is unknown. */
    private static int dirtyScan(JobGraph previous, List<JobDeclaration> declarations, Work work) {
        int prevCount = previous.nodeCount();
        int declCount = declarations.size();
        if (prevCount != declCount) {
            if (!work.spend(1)) {
                return -1;
            }
            return Math.abs(prevCount - declCount);
        }
        if (prevCount == 0) {
            return 0;
        }
        // Fast mismatch probe before building the full key table: when logical update ordinals
        // advance every tick, the first declaration already proves a rebuild is required.
        JobDeclaration probe = declarations.get(0);
        JobGraph.Node probePrev = previous.nodeByKey(probe.key());
        if (probePrev == null || !matches(probePrev, probe)) {
            if (!work.spend(2)) {
                return -1;
            }
            return 1;
        }
        Map<String, JobGraph.Node> byKey = new LinkedHashMap<>(Math.max(16, prevCount * 2));
        for (JobGraph.Node node : previous.nodes()) {
            if (!work.spend(1)) {
                return -1;
            }
            byKey.put(node.key(), node);
        }
        Set<String> seen = new LinkedHashSet<>(Math.max(16, declCount * 2));
        int changed = 0;
        int matched = 0;
        for (JobDeclaration declaration : declarations) {
            if (!work.spend(1)) {
                return -1;
            }
            JobGraph.Node node = byKey.get(declaration.key());
            if (!work.spend(1)) {
                return -1;
            }
            boolean matches = false;
            if (node != null) {
                if (!work.spend(declaration.predecessors().size())) {
                    return -1;
                }
                matches = matches(node, declaration);
            }
            if (!matches || !seen.add(declaration.key())) {
                changed++;
            } else {
                matched++;
            }
        }
        if (matched != prevCount) {
            changed++;
        }
        return changed;
    }

    /** Whether one previous node still carries exactly what one declaration declares; every field
     * the graph exposes is compared, so a reused graph answers the same as a rebuild would. */
    private static boolean matches(JobGraph.Node node, JobDeclaration declaration) {
        return node.logicalUpdateOrdinal() == declaration.logicalUpdateOrdinal()
            && node.handle() == declaration.handle()
            && node.level() == declaration.level()
            && node.priority() == declaration.priority()
            && node.shareClass() == declaration.shareClass()
            && node.siteClass() == declaration.siteClass()
            && node.batchKind() == declaration.batchKind()
            && node.batchBound() == declaration.batchBound()
            && node.splitIntent() == declaration.crossesDomains()
            && node.worldId().equals(declaration.worldId())
            && node.domainId().equals(declaration.domainId())
            && node.affinity().equals(declaration.affinity())
            && node.cancelScope().equals(declaration.cancelScope())
            && Objects.equals(node.range(), declaration.range())
            && node.readSet().equals(declaration.readSet())
            && node.writeSet().equals(declaration.writeSet())
            && node.ownerDemands().equals(declaration.ownerDemands())
            && node.predecessors().equals(declaration.predecessors());
    }

    /** The structural counter of one bounded recompute: one unit is one declaration, node or edge
     * touched. The counter never runs past its budget; the caller answers the refusal. */
    private static final class Work {

        private final int budget;
        private int used;

        private Work(int budget) {
            this.budget = budget;
        }

        private boolean spend(int units) {
            if (units < 0 || (long) used + units > budget) {
                return false;
            }
            used += units;
            return true;
        }

        private int used() {
            return used;
        }
    }

    private static Freeze exhausted(Work work) {
        return Freeze.refused(RejectCode.SCALE_BUDGET_EXCEEDED,
            "work budget exhausted after " + work.used() + " units", 0);
    }

    /** Freezes one tick's declarations with the pure planning slices on the fanout. Package entry
     * for the planning side's consistency tests; the production path reaches the same build through
     * the bounded recompute. */
    static Freeze freezeWithFanout(List<JobDeclaration> declarations, long tickIndex,
                                   long planSequence, long worldSetGeneration, int queueCap,
                                   PlanFanout fanout) {
        return freeze(declarations, tickIndex, planSequence, worldSetGeneration, queueCap,
            new Work(Integer.MAX_VALUE), fanout == null ? PlanFanout.INLINE : fanout);
    }

    /** Freezes one tick's declarations against one work budget, in thread. */
    private static Freeze freeze(List<JobDeclaration> declarations, long tickIndex,
                                 long planSequence, long worldSetGeneration, int queueCap,
                                 Work work) {
        return freeze(declarations, tickIndex, planSequence, worldSetGeneration, queueCap, work,
            PlanFanout.INLINE);
    }

    /** The freeze behind both entries: the pure slices it can split are handed to the fanout, while
     * validation, numbering, ordering and the work budget stay on the caller. */
    private static Freeze freeze(List<JobDeclaration> declarations, long tickIndex,
                                 long planSequence, long worldSetGeneration, int queueCap,
                                 Work work, PlanFanout fanout) {
        int initialSize = declarations == null ? 0 : declarations.size();
        List<JobDeclaration> input = new ArrayList<>(initialSize);
        for (JobDeclaration declaration : declarations == null ? List.<JobDeclaration>of()
            : declarations) {
            if (!work.spend(1)) {
                return exhausted(work);
            }
            input.add(declaration);
        }
        int cap = Math.max(1, queueCap);
        if (input.size() > cap) {
            // An unbounded job set is a hidden exhaustion: the intake refuses before the graph is
            // built rather than growing a queue nobody declared a bound for.
            return Freeze.refused(RejectCode.QUEUE_CAP_EXCEEDED,
                "declarations=" + input.size() + " cap=" + cap, input.size());
        }
        int refused = 0;
        int inputSize = input.size();
        Set<String> keys = null;
        String prevKey = null;
        boolean strictlyAscendingKeys = true;
        boolean noPredecessors = true;
        for (int i = 0; i < inputSize; i++) {
            JobDeclaration declaration = input.get(i);
            if (!work.spend(1)) {
                return exhausted(work);
            }
            String key = declaration.key();
            if (strictlyAscendingKeys) {
                if (prevKey != null && prevKey.compareTo(key) >= 0) {
                    strictlyAscendingKeys = false;
                    keys = new it.unimi.dsi.fastutil.objects.ObjectOpenHashSet<>(
                        Math.max(16, inputSize));
                    for (int k = 0; k < i; k++) {
                        keys.add(input.get(k).key());
                    }
                    if (!keys.add(key)) {
                        return Freeze.refused(RejectCode.WRITE_DENIED_NOT_OWNER,
                            "duplicate key " + key, inputSize);
                    }
                } else {
                    prevKey = key;
                }
            } else if (!keys.add(key)) {
                return Freeze.refused(RejectCode.WRITE_DENIED_NOT_OWNER,
                    "duplicate key " + key, inputSize);
            }
            // A batch bound of zero means "unbounded" in the frozen shape table, which is refused
            // instead of accepted: no queue of this kernel may grow without a declared bound.
            if (declaration.batchBound() <= 0) {
                return Freeze.refused(RejectCode.QUEUE_CAP_EXCEEDED,
                    "unbounded batch " + key, inputSize);
            }
            if (declaration.crossesWorlds()) {
                return Freeze.refused(RejectCode.CROSS_WORLD_WRITE_DENIED,
                    "cross-world job " + key, inputSize);
            }
            if (!declaration.predecessors().isEmpty()) {
                noPredecessors = false;
            }
        }
        if (!noPredecessors) {
            if (keys == null) {
                keys = new it.unimi.dsi.fastutil.objects.ObjectOpenHashSet<>(
                    Math.max(16, inputSize));
                for (int i = 0; i < inputSize; i++) {
                    keys.add(input.get(i).key());
                }
            }
            for (int i = 0; i < inputSize; i++) {
                JobDeclaration declaration = input.get(i);
                for (String predecessor : declaration.predecessors()) {
                    if (!work.spend(1)) {
                        return exhausted(work);
                    }
                    if (!keys.contains(predecessor)) {
                        return Freeze.refused(RejectCode.WRITE_DENIED_NOT_OWNER,
                            "unknown predecessor " + predecessor + " of " + declaration.key(),
                            inputSize);
                    }
                }
            }
        }
        if (noPredecessors && fanout != PlanFanout.INLINE && input.size() >= PARALLEL_MIN) {
            return parallelFreeze(input, tickIndex, planSequence, worldSetGeneration, cap, work,
                fanout);
        }

        List<JobDeclaration> sorted = new ArrayList<>(input);
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        sorted.sort(DECLARATION_ORDER);
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        Map<String, Long> ids = new LinkedHashMap<>();
        Map<Long, JobDeclaration> byId = new LinkedHashMap<>();
        long nextId = 1L;
        for (JobDeclaration declaration : sorted) {
            if (!work.spend(1)) {
                return exhausted(work);
            }
            ids.put(declaration.key(), nextId);
            byId.put(nextId, declaration);
            nextId++;
        }

        Map<Long, List<Long>> successors = new LinkedHashMap<>();
        Map<Long, Integer> indegree = new LinkedHashMap<>();
        for (JobDeclaration declaration : sorted) {
            if (!work.spend(1)) {
                return exhausted(work);
            }
            long nodeId = ids.get(declaration.key());
            indegree.put(nodeId, declaration.predecessors().size());
            for (String predecessor : declaration.predecessors()) {
                if (!work.spend(1)) {
                    return exhausted(work);
                }
                successors.computeIfAbsent(ids.get(predecessor), key -> new ArrayList<>())
                    .add(nodeId);
            }
        }
        for (List<Long> list : successors.values()) {
            list.sort(Comparator.naturalOrder());
        }

        PriorityQueue<JobGraph.Node> ready = new PriorityQueue<>(DRAIN_ORDER);
        for (JobDeclaration declaration : sorted) {
            long nodeId = ids.get(declaration.key());
            if (indegree.get(nodeId) == 0) {
                if (!work.spend(1)) {
                    return exhausted(work);
                }
                ready.add(node(nodeId, declaration, successors, List.of(), 0));
            }
        }

        List<JobGraph.Node> ordered = new ArrayList<>(sorted.size());
        Map<Long, Integer> positions = new LinkedHashMap<>();
        List<Long> roots = new ArrayList<>();
        while (!ready.isEmpty()) {
            if (!work.spend(1)) {
                return exhausted(work);
            }
            JobGraph.Node next = ready.poll();
            JobGraph.Node placed = new JobGraph.Node(next.nodeId(), next.key(), next.handle(),
                next.worldId(), next.domainId(), next.level(), next.predecessors(), next.successors(),
                next.priority(), next.affinity(), next.cancelScope(), next.readSet(), next.writeSet(),
                next.ownerDemands(), next.shareClass(), next.siteClass(), next.batchKind(),
                next.batchBound(), next.splitIntent(), ordered.size(), next.range(),
                next.logicalUpdateOrdinal());
            ordered.add(placed);
            positions.put(placed.nodeId(), placed.position());
            if (placed.root()) {
                roots.add(placed.nodeId());
            }
            for (Long successor : placed.successors()) {
                if (!work.spend(1)) {
                    return exhausted(work);
                }
                int left = indegree.get(successor) - 1;
                indegree.put(successor, left);
                if (left == 0) {
                    ready.add(node(successor, byId.get(successor), successors, List.of(), 0));
                }
            }
        }
        if (ordered.size() != sorted.size()) {
            int stuck = sorted.size() - ordered.size();
            return Freeze.refused(RejectCode.DAG_CYCLE, "nodes=" + stuck + " could not be ordered",
                refused);
        }

        List<Long> order = new ArrayList<>(ordered.size());
        Map<String, List<Long>> groups = new LinkedHashMap<>();
        int splitIntents = 0;
        for (JobGraph.Node node : ordered) {
            if (!work.spend(1)) {
                return exhausted(work);
            }
            order.add(node.nodeId());
            groups.computeIfAbsent(node.affinity(), key -> new ArrayList<>()).add(node.nodeId());
            if (node.splitIntent()) {
                splitIntents++;
            }
        }
        List<JobGraph.AffinityGroup> affinity = new ArrayList<>(groups.size());
        for (Map.Entry<String, List<Long>> entry : groups.entrySet()) {
            affinity.add(new JobGraph.AffinityGroup(entry.getKey(), entry.getValue()));
        }
        JobGraph graph = new JobGraph(tickIndex, planSequence, worldSetGeneration, ordered, order,
            roots, affinity, cap, splitIntents);
        return new Freeze(graph, null, "", refused);
    }

    /** Declarations one planning slice sorts or builds at a time; below the minimum the fanout costs
     * more than the work it would split. */
    private static final int PARALLEL_MIN = 256;
    private static final int PARALLEL_CHUNK = 256;

    /** The order inside one (world, domain) partition: level, then key. The partition already
     * carries the world and domain sort keys the global declaration order compares first. */
    private static int comparePartition(JobDeclaration a, JobDeclaration b) {
        int c = Integer.compare(a.level(), b.level());
        return c != 0 ? c : a.key().compareTo(b.key());
    }

    private static final Comparator<JobDeclaration> PARTITION_ORDER = JobGraphBuilder::comparePartition;

    private record Pair(String worldId, String domainId) {
    }

    /** The no-predecessor build split across the fanout: partitions are sorted and their nodes built
     * by slices, while numbering, the drain order, group order and the work budget stay here. A graph
     * with no predecessors drains in the total drain order, so one sort answers the sequence the
     * priority queue would have produced. */
    private static Freeze parallelFreeze(List<JobDeclaration> input, long tickIndex,
                                         long planSequence, long worldSetGeneration, int cap,
                                         Work work, PlanFanout fanout) {
        boolean singlePairInput = true;
        String firstWorld = input.get(0).worldId();
        String firstDomain = input.get(0).domainId();
        for (int i = 1, len = input.size(); i < len; i++) {
            JobDeclaration d = input.get(i);
            if (!firstWorld.equals(d.worldId()) || !firstDomain.equals(d.domainId())) {
                singlePairInput = false;
                break;
            }
        }
        List<JobDeclaration> sorted;
        if (singlePairInput && isPartitionSorted(input)) {
            sorted = input;
        } else {
            Map<Pair, List<JobDeclaration>> partitions = new java.util.TreeMap<>(
                Comparator.comparing(Pair::worldId).thenComparing(Pair::domainId));
            Pair lastPair = null;
            List<JobDeclaration> lastList = null;
            for (JobDeclaration declaration : input) {
                if (lastPair != null && lastPair.worldId().equals(declaration.worldId())
                    && lastPair.domainId().equals(declaration.domainId())) {
                    lastList.add(declaration);
                } else {
                    lastPair = new Pair(declaration.worldId(), declaration.domainId());
                    lastList = partitions.computeIfAbsent(lastPair,
                        pair -> new ArrayList<>(partitions.isEmpty() ? input.size() : 64));
                    lastList.add(declaration);
                }
            }
            List<List<List<JobDeclaration>>> chunks = new ArrayList<>(partitions.size());
            List<Runnable> sortTasks = new ArrayList<>();
            for (List<JobDeclaration> partition : partitions.values()) {
                if (isPartitionSorted(partition)) {
                    chunks.add(List.of(partition));
                    continue;
                }
                int size = partition.size();
                int chunkCap = Math.max(PARALLEL_CHUNK, (size + 7) / 8);
                List<List<JobDeclaration>> ofPartition = new ArrayList<>((size + chunkCap - 1) / chunkCap);
                for (int from = 0; from < size; from += chunkCap) {
                    List<JobDeclaration> chunk = new ArrayList<>(
                        partition.subList(from, Math.min(size, from + chunkCap)));
                    ofPartition.add(chunk);
                    sortTasks.add(() -> chunk.sort(PARTITION_ORDER));
                }
                chunks.add(ofPartition);
            }
            if (!sortTasks.isEmpty()) {
                fanout.runAll(sortTasks);
            }
            sorted = chunks.size() == 1
                ? mergeSortedParallel(chunks.get(0), fanout) : new ArrayList<>(input.size());
            if (chunks.size() > 1) {
                for (List<List<JobDeclaration>> ofPartition : chunks) {
                    sorted.addAll(mergeSortedParallel(ofPartition, fanout));
                }
            }
        }
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        if (!work.spend(input.size())) {
            return exhausted(work);
        }
        int count = sorted.size();
        JobGraph.Node[] initial = new JobGraph.Node[count];
        int buildChunk = Math.max(PARALLEL_CHUNK, (count + 47) / 48);
        List<Runnable> buildTasks = new ArrayList<>((count + buildChunk - 1) / buildChunk);
        for (int from = 0; from < count; from += buildChunk) {
            int start = from;
            int end = Math.min(count, from + buildChunk);
            buildTasks.add(() -> {
                for (int index = start; index < end; index++) {
                    initial[index] = node(index + 1L, sorted.get(index), Map.of(), List.of(), index);
                }
            });
        }
        fanout.runAll(buildTasks);
        if (!work.spend(count)) {
            return exhausted(work);
        }
        boolean alreadyDrained = true;
        for (int i = 1; i < count; i++) {
            if (compareDrain(initial[i - 1], initial[i]) > 0) {
                alreadyDrained = false;
                break;
            }
        }
        List<JobGraph.Node> ordered;
        List<Long> roots = null;
        boolean allRoots = true;
        if (alreadyDrained) {
            ordered = java.util.Arrays.asList(initial);
            for (int i = 0; i < count; i++) {
                if (!initial[i].root()) {
                    allRoots = false;
                    roots = new ArrayList<>(count);
                    for (int j = 0; j < i; j++) {
                        roots.add(initial[j].nodeId());
                    }
                    for (int j = i + 1; j < count; j++) {
                        if (initial[j].root()) {
                            roots.add(initial[j].nodeId());
                        }
                    }
                    break;
                }
            }
        } else {
            roots = new ArrayList<>(count);
            allRoots = false;
            List<JobGraph.Node> drained = new ArrayList<>(count);
            for (JobGraph.Node node : initial) {
                drained.add(node);
            }
            drained.sort(DRAIN_ORDER);
            ordered = new ArrayList<>(count);
            for (JobGraph.Node next : drained) {
                JobGraph.Node placed = new JobGraph.Node(next.nodeId(), next.key(), next.handle(),
                    next.worldId(), next.domainId(), next.level(), next.predecessors(),
                    next.successors(), next.priority(), next.affinity(), next.cancelScope(),
                    next.readSet(), next.writeSet(), next.ownerDemands(), next.shareClass(),
                    next.siteClass(), next.batchKind(), next.batchBound(), next.splitIntent(),
                    ordered.size(), next.range(), next.logicalUpdateOrdinal());
                ordered.add(placed);
                if (placed.root()) {
                    roots.add(placed.nodeId());
                }
            }
        }
        if (!work.spend(ordered.size())) {
            return exhausted(work);
        }
        int orderedSize = ordered.size();
        Long[] orderArr = new Long[orderedSize];
        Map<String, List<Long>> groups = new LinkedHashMap<>();
        String lastAffinity = null;
        List<Long> lastAffinityGroup = null;
        int splitIntents = 0;
        for (int i = 0; i < orderedSize; i++) {
            JobGraph.Node node = ordered.get(i);
            Long id = node.nodeId();
            orderArr[i] = id;
            String aff = node.affinity();
            if (lastAffinity != null && (lastAffinity == aff || lastAffinity.equals(aff))) {
                lastAffinityGroup.add(id);
            } else {
                lastAffinity = aff;
                lastAffinityGroup = groups.computeIfAbsent(aff,
                    key -> new ArrayList<>(groups.isEmpty() ? orderedSize : 16));
                lastAffinityGroup.add(id);
            }
            if (node.splitIntent()) {
                splitIntents++;
            }
        }
        List<Long> immutableOrder = List.of(orderArr);
        List<Long> immutableRoots = (allRoots || roots.size() == orderedSize)
            ? immutableOrder : List.copyOf(roots);
        List<JobGraph.AffinityGroup> affinity = new ArrayList<>(groups.size());
        for (Map.Entry<String, List<Long>> entry : groups.entrySet()) {
            List<Long> groupNodes = entry.getValue().size() == orderedSize
                ? immutableOrder : entry.getValue();
            affinity.add(new JobGraph.AffinityGroup(entry.getKey(), groupNodes));
        }
        JobGraph graph = new JobGraph(tickIndex, planSequence, worldSetGeneration, ordered,
            immutableOrder, immutableRoots, affinity, cap, splitIntents);
        return new Freeze(graph, null, "", 0);
    }

    /** Merges the sorted chunks of one partition using bottom-up pairwise merge with no heap boxing. */
    private static boolean isPartitionSorted(List<JobDeclaration> list) {
        int n = list.size();
        for (int i = 1; i < n; i++) {
            if (comparePartition(list.get(i - 1), list.get(i)) > 0) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static List<JobDeclaration> mergeSortedParallel(List<List<JobDeclaration>> chunks,
                                                            PlanFanout fanout) {
        if (chunks.isEmpty()) {
            return List.of();
        }
        if (chunks.size() == 1) {
            return chunks.get(0);
        }
        List<List<JobDeclaration>> current = chunks;
        while (current.size() > 1) {
            int pairs = (current.size() + 1) / 2;
            List<JobDeclaration>[] nextArr = new List[pairs];
            if (pairs == 1) {
                nextArr[0] = mergeTwo(current.get(0), current.get(1));
            } else {
                List<Runnable> mergeTasks = new ArrayList<>(pairs);
                List<List<JobDeclaration>> stage = current;
                for (int p = 0; p < pairs; p++) {
                    int idx = p;
                    int leftIdx = p * 2;
                    int rightIdx = leftIdx + 1;
                    if (rightIdx >= stage.size()) {
                        nextArr[idx] = stage.get(leftIdx);
                    } else {
                        mergeTasks.add(() -> nextArr[idx] = mergeTwo(stage.get(leftIdx),
                            stage.get(rightIdx)));
                    }
                }
                fanout.runAll(mergeTasks);
            }
            current = java.util.Arrays.asList(nextArr);
        }
        return current.get(0);
    }

    private static List<JobDeclaration> mergeTwo(List<JobDeclaration> left,
                                                 List<JobDeclaration> right) {
        int ls = left.size();
        int rs = right.size();
        List<JobDeclaration> merged = new ArrayList<>(ls + rs);
        int li = 0;
        int ri = 0;
        while (li < ls && ri < rs) {
            JobDeclaration a = left.get(li);
            JobDeclaration b = right.get(ri);
            if (comparePartition(a, b) <= 0) {
                merged.add(a);
                li++;
            } else {
                merged.add(b);
                ri++;
            }
        }
        while (li < ls) {
            merged.add(left.get(li++));
        }
        while (ri < rs) {
            merged.add(right.get(ri++));
        }
        return merged;
    }

    private static JobGraph.Node node(long nodeId, JobDeclaration declaration,
                                      Map<Long, List<Long>> successors, List<Long> ignored,
                                      int position) {
        return new JobGraph.Node(nodeId, declaration.key(), declaration.handle(),
            declaration.worldId(), declaration.domainId(), declaration.level(),
            declaration.predecessors(), successors.getOrDefault(nodeId, List.of()),
            declaration.priority(), declaration.affinity(), declaration.cancelScope(),
            declaration.readSet(), declaration.writeSet(), declaration.ownerDemands(),
            declaration.shareClass(), declaration.siteClass(), declaration.batchKind(),
            declaration.batchBound(), declaration.crossesDomains(), position, declaration.range(),
            declaration.logicalUpdateOrdinal());
    }
}
