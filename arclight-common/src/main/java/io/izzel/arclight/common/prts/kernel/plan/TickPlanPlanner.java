/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.plan;

import io.izzel.arclight.common.prts.kernel.plan.TickPlanStore;
import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraphBuilder;
import io.izzel.arclight.common.prts.kernel.jobs.PlanFanout;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import io.izzel.arclight.common.prts.kernel.shares.ShareTable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Builds one plan. Every input is a frozen value - the tick, the plan sequence, the world set and
 * its generation, the control frame of the previous tick, the declarations and the share table - and
 * no input carries a timestamp, so no clock can reach the plan. The content hash of the plan is a
 * fold over the plan itself, which makes two plans of the same input comparable without keeping
 * either of them. */
public final class TickPlanPlanner {

    /** What one build was given. {@code previousGraph} is the graph the newest plan published, or
     * null on the first build of a planning life; it is the only input the bounded recompute reads
     * to avoid rebuilding a graph the declarations did not change. */
    public record Input(long tickIndex, long planSequence, long worldSetGeneration,
                        List<String> worlds, List<String> declaredDomains, TickPlanStore.Control control,
                        List<JobDeclaration> declarations, ShareTable shareTable, int queueCap,
                        TickPlanStore.Feedback feedback, JobGraph previousGraph) {

        public Input {
            worlds = List.copyOf(worlds);
            declaredDomains = List.copyOf(declaredDomains);
            declarations = List.copyOf(declarations);
        }

        /** The first build of a planning life: no previous graph is available to reuse. */
        public Input(long tickIndex, long planSequence, long worldSetGeneration, List<String> worlds,
                     List<String> declaredDomains, TickPlanStore.Control control,
                     List<JobDeclaration> declarations, ShareTable shareTable, int queueCap,
                     TickPlanStore.Feedback feedback) {
            this(tickIndex, planSequence, worldSetGeneration, worlds, declaredDomains, control,
                declarations, shareTable, queueCap, feedback, null);
        }
    }

    /** Deterministic structural counts of one build. They are not a clock and not a cost: they only
     * say how much of the plan's structure each declared domain contributed. */
    public record ModeCounts(Map<String, Long> nodesByDomain, Map<String, Long> modesByDomain) {

        public ModeCounts {
            nodesByDomain = Map.copyOf(nodesByDomain == null ? Map.of() : nodesByDomain);
            modesByDomain = Map.copyOf(modesByDomain == null ? Map.of() : modesByDomain);
        }

        public static ModeCounts empty() {
            return new ModeCounts(Map.of(), Map.of());
        }
    }

    /** What one build produced. A refused build carries the code and names the item; it publishes no
     * partial plan. {@code recompute} is the bounded recompute answer this build was made from, or
     * null when the build was refused before the graph was asked for. */
    public record Result(TickPlan plan, RejectCode code, String item, ModeCounts counts,
                         JobGraphBuilder.Recompute recompute) {

        public Result(TickPlan plan, RejectCode code, String item) {
            this(plan, code, item, ModeCounts.empty(), null);
        }

        public Result(TickPlan plan, RejectCode code, String item, ModeCounts counts) {
            this(plan, code, item, counts, null);
        }

        public boolean ok() {
            return plan != null;
        }

        static Result refused(RejectCode code, String item) {
            return new Result(null, code, item);
        }
    }

    private static final long OFFSET_BASIS = 0xcbf29ce484222325L;
    private static final long PRIME = 0x100000001b3L;

    private TickPlanPlanner() {
    }

    /** Builds the plan of one tick with the normal (untriggered) graph recompute. */
    public static Result plan(Input input) {
        return plan(input, false, PlanFanout.INLINE);
    }

    /** Builds the plan of one tick. When {@code postponeRebuild} is true and a previous graph is
     * available, the real B2 action reuses that graph instead of asking the bounded recompute to
     * rebuild it; every other input is still planned normally. */
    public static Result plan(Input input, boolean postponeRebuild) {
        return plan(input, postponeRebuild, PlanFanout.INLINE);
    }

    /** The same build with the pure graph slices handed to the fanout; ordering, numbering and the
     * work budget stay on this thread. */
    public static Result plan(Input input, boolean postponeRebuild, PlanFanout fanout) {
        if (input == null) {
            return Result.refused(RejectCode.COUNTER_MISSING, "input");
        }
        TickPlanStore.Control control = input.control();
        if (control == null || !control.observed()) {
            // The five values of the previous tick are an input, not a suggestion: a planning period
            // that has none refuses to build instead of planning from zeroes nobody measured.
            return Result.refused(RejectCode.COUNTER_MISSING, "control frame");
        }
        TickPlanStore.Feedback feedback = input.feedback() == null ? TickPlanStore.Feedback.none()
            : input.feedback();
        if (feedback.observed() && !feedback.tickScoped()) {
            // The control plane takes the readings of one tick. A frame taken over a window is
            // refused here rather than folded into a plan, so the two exits cannot be crossed at
            // the one point where the crossing would matter.
            return Result.refused(RejectCode.COUNTER_MISSING, "feedback scope " + feedback.scope());
        }
        if (input.shareTable() == null) {
            return Result.refused(RejectCode.COUNTER_MISSING, "share table");
        }
        if (input.worldSetGeneration() < control.worldSetGeneration()) {
            return Result.refused(RejectCode.WORLD_LIFECYCLE_DENIED,
                "world set generation " + input.worldSetGeneration() + " < "
                    + control.worldSetGeneration());
        }
        if (input.planSequence() <= control.planSequence()) {
            return Result.refused(RejectCode.COMMIT_ORDER_VIOLATION,
                "plan sequence " + input.planSequence() + " <= " + control.planSequence());
        }
        // The planning period never calls the unbudgeted freeze: the recompute charges the dirty
        // scan and the fallback rebuild against two explicit work budgets derived from the queue
        // bound, so a changed graph is rebuilt only inside its declared budget.
        int queueCap = Math.max(1, input.queueCap());
        JobGraphBuilder.Recompute recompute;
        JobGraph graph;
        if (postponeRebuild && input.previousGraph() != null) {
            graph = input.previousGraph();
            recompute = new JobGraphBuilder.Recompute(graph, JobGraphBuilder.RecomputeMode.REUSED,
                null, "", 0, 0, 0, 0, 0);
        } else {
            recompute = JobGraphBuilder.recompute(
                new JobGraphBuilder.RecomputeRequest(input.previousGraph(), input.declarations(),
                    input.tickIndex(), input.planSequence(), input.worldSetGeneration(), queueCap,
                    JobGraphBuilder.scanWorkBudget(queueCap),
                    JobGraphBuilder.fullWorkBudget(queueCap), fanout));
            if (!recompute.ok()) {
                return new Result(null, recompute.code(), recompute.item(), ModeCounts.empty(),
                    recompute);
            }
            graph = recompute.graph();
        }
        int unknownSites = 0;
        for (JobGraph.Node node : graph.nodes()) {
            if (node.siteClass() == JobDeclaration.SiteClass.UNKNOWN) {
                unknownSites++;
            }
        }

        List<Long> topologicalOrder = new ArrayList<>(graph.order());
        List<TickPlan.CommitStep> commitOrder = new ArrayList<>(graph.nodes().size() + graph.splitIntents());
        int position = 0;
        List<String> orderedWorlds = worldOrder(input.worlds(), graph);
        for (String world : orderedWorlds) {
            List<JobGraph.Node> ofWorld = new ArrayList<>(orderedWorlds.size() == 1 ? graph.nodes().size() : 16);
            boolean sorted = true;
            int prevPosition = Integer.MIN_VALUE;
            for (JobGraph.Node node : graph.nodes()) {
                if (node.worldId().equals(world)) {
                    int nodePosition = node.position();
                    if (nodePosition < prevPosition) {
                        sorted = false;
                    }
                    prevPosition = nodePosition;
                    ofWorld.add(node);
                }
            }
            if (!sorted) {
                ofWorld.sort((left, right) -> Integer.compare(left.position(), right.position()));
            }
            for (JobGraph.Node node : ofWorld) {
                commitOrder.add(new TickPlan.CommitStep(position++, node.worldId(), node.domainId(),
                    node.key(), node.nodeId(), node.batchKind(), node.batchBound(), false));
                if (node.splitIntent()) {
                    // A job whose write set spans domains is split into the in-domain job and an
                    // intent: the intent gets its own frozen position, so the channel that executes
                    // it later has an order to follow.
                    commitOrder.add(new TickPlan.CommitStep(position++, node.worldId(), "intent",
                        node.key(), node.nodeId(), node.batchKind(), node.batchBound(), true));
                }
            }
        }

        List<TickPlan.DomainMode> modes = modes(input, graph, unknownSites, feedback);
        Map<String, Long> nodesByDomain = new TreeMap<>();
        for (JobGraph.Node node : graph.nodes()) {
            nodesByDomain.merge(node.domainId(), 1L, Long::sum);
        }
        Map<String, Long> modesByDomain = new TreeMap<>();
        for (TickPlan.DomainMode mode : modes) {
            modesByDomain.merge(mode.domainId(), 1L, Long::sum);
        }
        ModeCounts counts = new ModeCounts(nodesByDomain, modesByDomain);
        long hash = contentHash(input, graph, commitOrder, modes, unknownSites, feedback);
        TickPlan plan = new TickPlan(input.tickIndex(), input.planSequence(),
            input.worldSetGeneration(), input.worlds(), graph, topologicalOrder, commitOrder,
            input.shareTable(), modes, unknownSites, graph.splitIntents(), hash, feedback);
        return new Result(plan, null, "", counts, recompute);
    }

    /** Worlds in the order the world set gave them, then any world only a declaration named. */
    private static List<String> worldOrder(List<String> worlds, JobGraph graph) {
        Set<String> ordered = new LinkedHashSet<>(worlds);
        List<String> extra = new ArrayList<>();
        for (JobGraph.Node node : graph.nodes()) {
            if (!ordered.contains(node.worldId())) {
                extra.add(node.worldId());
            }
        }
        extra.sort(String::compareTo);
        ordered.addAll(extra);
        return new ArrayList<>(ordered);
    }

    private static List<TickPlan.DomainMode> modes(Input input, JobGraph graph, int unknownSites,
                                                  TickPlanStore.Feedback feedback) {
        Map<String, List<JobGraph.Node>> byPair = new LinkedHashMap<>();
        for (JobGraph.Node node : graph.nodes()) {
            byPair.computeIfAbsent(node.worldId() + "/" + node.domainId(),
                key -> new ArrayList<>()).add(node);
        }
        Set<String> domains = new LinkedHashSet<>(input.declaredDomains());
        for (JobGraph.Node node : graph.nodes()) {
            domains.add(node.domainId());
        }
        List<String> sortedDomains = new ArrayList<>(domains);
        sortedDomains.sort(String::compareTo);
        boolean degraded = input.control() != null
            && input.control().degradeState() != null
            && input.control().degradeState().startsWith("degraded");
        // The two readings the planning period used to publish and nobody consumed: a declared pair
        // is held conservative for one tick after the previous plan was refused and for one tick
        // after it met an unknown site. The carry is driven by the tick deltas, so it fades by
        // itself; the totals and the rate travel with the plan as values it was planned against.
        boolean carryUnknown = feedback.observed() && feedback.tickUnknownSites() > 0L;
        boolean carryDegraded = feedback.observed() && feedback.tickFailures() > 0L;
        List<TickPlan.DomainMode> modes = new ArrayList<>();
        for (String world : worldOrder(input.worlds(), graph)) {
            for (String domain : sortedDomains) {
                List<JobGraph.Node> nodes = byPair.get(world + "/" + domain);
                if (nodes == null || nodes.isEmpty()) {
                    modes.add(new TickPlan.DomainMode(world, domain, TickPlan.Mode.DEFERRED,
                        TickPlan.Reason.NO_DECLARATION));
                    continue;
                }
                boolean unknown = false;
                boolean serial = false;
                ShareClass shareClass = null;
                for (JobGraph.Node node : nodes) {
                    unknown |= node.siteClass() == JobDeclaration.SiteClass.UNKNOWN;
                    serial |= node.siteClass() == JobDeclaration.SiteClass.SERIAL;
                    shareClass = node.shareClass();
                }
                if (carryUnknown || unknown) {
                    modes.add(new TickPlan.DomainMode(world, domain, TickPlan.Mode.CONSERVATIVE,
                        TickPlan.Reason.UNKNOWN_SITE));
                    continue;
                }
                if (carryDegraded) {
                    modes.add(new TickPlan.DomainMode(world, domain, TickPlan.Mode.CONSERVATIVE,
                        TickPlan.Reason.DEGRADED));
                    continue;
                }
                if (serial) {
                    modes.add(new TickPlan.DomainMode(world, domain, TickPlan.Mode.CONSERVATIVE,
                        TickPlan.Reason.DECLARED_SERIAL));
                    continue;
                }
                if (overrun(input.shareTable(), world, shareClass)) {
                    modes.add(new TickPlan.DomainMode(world, domain, TickPlan.Mode.CONSERVATIVE,
                        TickPlan.Reason.SHARE_EXHAUSTED));
                    continue;
                }
                modes.add(new TickPlan.DomainMode(world, domain,
                    degraded ? TickPlan.Mode.CONSERVATIVE : TickPlan.Mode.ACTIVE,
                    degraded ? TickPlan.Reason.DEGRADED : TickPlan.Reason.NONE));
            }
        }
        return modes;
    }

    private static boolean overrun(ShareTable table, String world, ShareClass shareClass) {
        if (table == null || shareClass == null) {
            return false;
        }
        ShareTable.ShareRow row = table.row(world, shareClass);
        return row != null && row.overrun();
    }

    /** The content hash of one plan: a fold over the identity of the plan and of every step it
     * orders. Two plans of the same input fold to the same value without either being kept. */
    /** The content hash of one plan: a fold over the identity of the plan and of every step it
     * orders. Each field is folded where it is read, so the hash is the same sequence of characters
     * the concatenation wrote without building any of them. Two plans of the same input fold to the
     * same value without either being kept. */
    private static long contentHash(Input input, JobGraph graph, List<TickPlan.CommitStep> steps,
                                    List<TickPlan.DomainMode> modes, int unknownSites,
                                    TickPlanStore.Feedback feedback) {
        long hash = OFFSET_BASIS;
        hash = foldLong(hash, input.tickIndex());
        hash = foldLong(hash, input.planSequence());
        hash = foldLong(hash, input.worldSetGeneration());
        for (String world : input.worlds()) {
            hash = fold(hash, "w:");
            hash = fold(hash, world);
        }
        for (JobGraph.Node node : graph.nodes()) {
            hash = fold(hash, "n:");
            hash = fold(hash, node.key());
            hash = foldChar(hash, '#');
            hash = foldLong(hash, node.position());
        }
        // The commit order is built with strictly increasing positions, so its list is already the
        // sorted order the old map rebuilt; a duplicate place cannot come out of a plan.
        for (TickPlan.CommitStep step : steps) {
            hash = fold(hash, "c:");
            hash = foldLong(hash, step.position());
            hash = foldChar(hash, ':');
            hash = fold(hash, step.worldId());
            hash = foldChar(hash, ':');
            hash = fold(hash, step.domainId());
            hash = foldChar(hash, ':');
            hash = fold(hash, step.nodeKey());
            hash = foldChar(hash, ':');
            hash = fold(hash, step.intent() ? "true" : "false");
        }
        for (TickPlan.DomainMode mode : modes) {
            hash = fold(hash, "m:");
            hash = fold(hash, mode.worldId());
            hash = foldChar(hash, ':');
            hash = fold(hash, mode.domainId());
            hash = foldChar(hash, ':');
            hash = fold(hash, mode.mode().toString());
            hash = foldChar(hash, ':');
            hash = fold(hash, mode.reason().toString());
        }
        hash = fold(hash, "u:");
        hash = foldLong(hash, unknownSites);
        if (feedback.observed()) {
            hash = fold(hash, "f:");
            hash = fold(hash, feedback.scope());
            hash = foldChar(hash, ':');
            hash = foldLong(hash, feedback.tickIndex());
            hash = foldChar(hash, ':');
            hash = foldLong(hash, feedback.tickFailures());
            hash = foldChar(hash, ':');
            hash = foldLong(hash, feedback.tickUnknownSites());
            hash = foldChar(hash, ':');
            hash = foldLong(hash, feedback.totalFailures());
            hash = foldChar(hash, ':');
            hash = foldLong(hash, feedback.totalUnknownSites());
        }
        return hash;
    }

    /** One character of the fold: the one step every piece of a plan hash is made of. */
    static long foldChar(long hash, char value) {
        return (hash ^ value) * PRIME;
    }

    /** Folds the decimal text of a value without building it; a negative value keeps the sign the
     * concatenation would have written. */
    static long foldLong(long hash, long value) {
        if (value < 0L) {
            if (value == Long.MIN_VALUE) {
                return fold(hash, Long.toString(value));
            }
            hash = foldChar(hash, '-');
            value = -value;
        }
        if (value == 0L) {
            return foldChar(hash, '0');
        }
        long divisor = 1L;
        long scaled = value;
        while (scaled >= 10L) {
            scaled /= 10L;
            divisor *= 10L;
        }
        for (; divisor > 0L; divisor /= 10L) {
            hash = foldChar(hash, (char) ('0' + (value / divisor) % 10L));
        }
        return hash;
    }

    private static long fold(long hash, String text) {
        long value = hash;
        for (int index = 0; index < text.length(); index++) {
            value ^= text.charAt(index);
            value *= PRIME;
        }
        return value;
    }
}
