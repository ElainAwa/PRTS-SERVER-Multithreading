/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.plan;

import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.shares.ShareTable;

import java.util.List;
import java.util.Objects;

/** One tick, frozen. The plan is built once, published once and then only read: the job graph, its
 * topological order, the commit order derived from it and grouped by world, the share table it was
 * planned against, the mode of every (world, domain) pair and the world set generation. */
public final class TickPlan {

    private final long tickIndex;
    private final long planSequence;
    private final long worldSetGeneration;
    private final List<String> worlds;
    private final JobGraph graph;
    private final List<Long> topologicalOrder;
    private final List<CommitStep> commitOrder;
    private final ShareTable shareTable;
    private final List<DomainMode> domainModes;
    private final int unknownSites;
    private final int splitIntents;
    private final TickPlanStore.Feedback feedback;
    private volatile boolean hashComputed;
    private long cachedContentHash;

    public TickPlan(long tickIndex, long planSequence, long worldSetGeneration,
                    List<String> worlds, JobGraph graph, List<Long> topologicalOrder,
                    List<CommitStep> commitOrder, ShareTable shareTable,
                    List<DomainMode> domainModes, int unknownSites, int splitIntents,
                    long contentHash, TickPlanStore.Feedback feedback) {
        this.tickIndex = tickIndex;
        this.planSequence = planSequence;
        this.worldSetGeneration = worldSetGeneration;
        this.worlds = List.copyOf(worlds);
        this.graph = graph;
        this.topologicalOrder = List.copyOf(topologicalOrder);
        this.commitOrder = List.copyOf(commitOrder);
        this.shareTable = shareTable;
        this.domainModes = List.copyOf(domainModes);
        this.unknownSites = unknownSites;
        this.splitIntents = splitIntents;
        this.cachedContentHash = contentHash;
        this.hashComputed = true;
        this.feedback = feedback;
    }

    TickPlan(long tickIndex, long planSequence, long worldSetGeneration,
             List<String> worlds, JobGraph graph, List<Long> topologicalOrder,
             List<CommitStep> commitOrder, ShareTable shareTable,
             List<DomainMode> domainModes, int unknownSites, int splitIntents,
             TickPlanStore.Feedback feedback) {
        this(tickIndex, planSequence, worldSetGeneration, worlds, graph, topologicalOrder,
            commitOrder, shareTable, domainModes, unknownSites, splitIntents, feedback, false);
    }

    TickPlan(long tickIndex, long planSequence, long worldSetGeneration,
             List<String> worlds, JobGraph graph, List<Long> topologicalOrder,
             List<CommitStep> commitOrder, ShareTable shareTable,
             List<DomainMode> domainModes, int unknownSites, int splitIntents,
             TickPlanStore.Feedback feedback, boolean trustedImmutableCommitOrder) {
        this.tickIndex = tickIndex;
        this.planSequence = planSequence;
        this.worldSetGeneration = worldSetGeneration;
        this.worlds = List.copyOf(worlds);
        this.graph = graph;
        this.topologicalOrder = List.copyOf(topologicalOrder);
        this.commitOrder = trustedImmutableCommitOrder ? commitOrder : List.copyOf(commitOrder);
        this.shareTable = shareTable;
        this.domainModes = List.copyOf(domainModes);
        this.unknownSites = unknownSites;
        this.splitIntents = splitIntents;
        this.feedback = feedback;
    }

    public long tickIndex() {
        return tickIndex;
    }

    public long planSequence() {
        return planSequence;
    }

    public long worldSetGeneration() {
        return worldSetGeneration;
    }

    public List<String> worlds() {
        return worlds;
    }

    public JobGraph graph() {
        return graph;
    }

    public List<Long> topologicalOrder() {
        return topologicalOrder;
    }

    public List<CommitStep> commitOrder() {
        return commitOrder;
    }

    public ShareTable shareTable() {
        return shareTable;
    }

    public List<DomainMode> domainModes() {
        return domainModes;
    }

    public int unknownSites() {
        return unknownSites;
    }

    public int splitIntents() {
        return splitIntents;
    }

    public long contentHash() {
        if (!hashComputed) {
            cachedContentHash = TickPlanPlanner.computeContentHash(tickIndex, planSequence,
                worldSetGeneration, worlds, graph, commitOrder, domainModes, unknownSites,
                feedback == null ? TickPlanStore.Feedback.none() : feedback);
            hashComputed = true;
        }
        return cachedContentHash;
    }

    public TickPlanStore.Feedback feedback() {
        return feedback;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof TickPlan that
            && tickIndex == that.tickIndex
            && planSequence == that.planSequence
            && worldSetGeneration == that.worldSetGeneration
            && unknownSites == that.unknownSites
            && splitIntents == that.splitIntents
            && contentHash() == that.contentHash()
            && Objects.equals(worlds, that.worlds)
            && Objects.equals(graph, that.graph)
            && Objects.equals(topologicalOrder, that.topologicalOrder)
            && Objects.equals(commitOrder, that.commitOrder)
            && Objects.equals(shareTable, that.shareTable)
            && Objects.equals(domainModes, that.domainModes)
            && Objects.equals(feedback, that.feedback);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tickIndex, planSequence, worldSetGeneration, worlds, graph,
            topologicalOrder, commitOrder, shareTable, domainModes, unknownSites, splitIntents,
            contentHash(), feedback);
    }

    /** One step of the commit order. The position is the only order the commit layer may follow. */
    public record CommitStep(int position, String worldId, String domainId, String nodeKey,
                             long nodeId, int batchKind, int batchBound, boolean intent) {
    }

    /** The mode one (world, domain) pair runs in this tick, and the reason it holds it. */
    public record DomainMode(String worldId, String domainId, Mode mode, Reason reason) {
    }

    /** The mode of one pair: a conservative pair runs alone, a deferred pair runs nothing. */
    public enum Mode {
        ACTIVE,
        CONSERVATIVE,
        DEFERRED,
        DISABLED
    }

    public enum Reason {
        NONE,
        UNKNOWN_SITE,
        DECLARED_SERIAL,
        SHARE_EXHAUSTED,
        DEGRADED,
        NO_DECLARATION,
        WORLD_SET_CHANGED
    }

    public CommitStep step(int position) {
        for (CommitStep step : commitOrder) {
            if (step.position() == position) {
                return step;
            }
        }
        return null;
    }

    /** The commit steps of one pair, in plan order. */
    public List<CommitStep> stepsOf(String worldId, String domainId) {
        List<CommitStep> steps = new java.util.ArrayList<>();
        for (CommitStep step : commitOrder) {
            if (step.worldId().equals(worldId) && step.domainId().equals(domainId)) {
                steps.add(step);
            }
        }
        return steps;
    }

    public DomainMode modeOf(String worldId, String domainId) {
        for (DomainMode mode : domainModes) {
            if (mode.worldId().equals(worldId) && mode.domainId().equals(domainId)) {
                return mode;
            }
        }
        return null;
    }
}
