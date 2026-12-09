/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec;

import io.izzel.arclight.common.prts.kernel.generic.ExecutionCohort;
import io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * One component-local native stage graph: the per-row read nodes run on the shared pool, one owner
 * barrier depends on every read of this component (not a world-wide barrier), and the seat-ordered
 * owner consume nodes depend on the barrier. Only the barrier and the consume nodes are in the
 * explicit owner key set, so they run on the owner thread while the reads stay on the pool.
 *
 * <p>Every node carries its real identity and resources: the frozen plan sequence and world-set
 * generation, its own read/write domain refs and owner demands and its logical update ordinal. A
 * caller must therefore pass the wave's actual leased domains and the ticket's actual write/owner
 * demands, not empty placeholders. The deadline is an absolute monotonic value from the caller.
 *
 * <p>A barrier fault or a consume throw fails its node and cancels the rest; the caller's cleanup is
 * enqueued on the owner at whole-graph completion and any failure (enqueue or body) is routed to the
 * failure sink so the parent can keep the effect right instead of losing it.
 */
public final class NativeStageGraph {

    /** One stage node: its stable key, seat, real resources and the body to run. */
    public record Stage(String key, int seat, List<JobDeclaration.DomainRef> reads,
                        List<JobDeclaration.DomainRef> writes,
                        List<JobDeclaration.OwnerDemand> owners, long logicalUpdateOrdinal,
                        Runnable body) {

        public Stage {
            Objects.requireNonNull(key, "key");
            reads = List.copyOf(reads == null ? List.of() : reads);
            writes = List.copyOf(writes == null ? List.of() : writes);
            owners = List.copyOf(owners == null ? List.of() : owners);
            Objects.requireNonNull(body, "body");
        }
    }

    /** The whole component graph: identity, reads, the barrier that owns seal/handoff, then consumes. */
    public record Plan(String updateKey, String worldId, long worldEpoch, long tick,
                       long planSequence, long worldSetGeneration, long deadlineNanos,
                       List<Stage> reads, Stage barrier, List<Stage> consumes) {

        public Plan {
            Objects.requireNonNull(updateKey, "updateKey");
            Objects.requireNonNull(worldId, "worldId");
            if (worldId.isEmpty()) {
                throw new IllegalArgumentException("a stage graph names a real world");
            }
            reads = List.copyOf(reads == null ? List.of() : reads);
            consumes = List.copyOf(consumes == null ? List.of() : consumes);
            Objects.requireNonNull(barrier, "barrier");
        }
    }

    private NativeStageGraph() {
    }

    public static GenericJobExecutor.Execution run(GenericJobExecutor executor, Plan plan,
                                                   Consumer<Runnable> ownerDispatch,
                                                   Runnable ownerCleanup) {
        return run(executor, plan, ownerDispatch, ownerCleanup, null);
    }

    /**
     * Builds and starts the component graph. Owner nodes are enqueued through {@code ownerDispatch}
     * and run at the owner's own point; the call returns once every node is submitted or enqueued and
     * never waits. {@code cleanupFailure} receives any cleanup failure (both a refused enqueue and a
     * thrown cleanup body) so the parent account/ticket records PARTIAL rather than losing the right.
     */
    public static GenericJobExecutor.Execution run(GenericJobExecutor executor, Plan plan,
                                                   Consumer<Runnable> ownerDispatch,
                                                   Runnable ownerCleanup,
                                                   Consumer<Throwable> cleanupFailure) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(ownerDispatch, "ownerDispatch");
        List<JobGraph.Node> nodes = new ArrayList<>();
        List<Long> order = new ArrayList<>();
        Map<String, Runnable> bodies = new LinkedHashMap<>();
        Set<String> ownerKeys = new LinkedHashSet<>();
        List<String> readKeys = new ArrayList<>();
        long barrierId = plan.reads().size() + 1L;
        long id = 0L;
        for (Stage read : plan.reads()) {
            long nodeId = ++id;
            readKeys.add(read.key());
            nodes.add(parallel(nodeId, plan, read, List.of(), List.of(barrierId)));
            order.add(nodeId);
            bodies.put(read.key(), read.body());
        }
        id = barrierId;
        List<Long> barrierSuccessors = plan.consumes().isEmpty() ? List.of() : List.of(barrierId + 1);
        nodes.add(serial(barrierId, plan, plan.barrier(), List.copyOf(readKeys), barrierSuccessors));
        order.add(barrierId);
        bodies.put(plan.barrier().key(), plan.barrier().body());
        ownerKeys.add(plan.barrier().key());
        for (int index = 0; index < plan.consumes().size(); index++) {
            Stage consume = plan.consumes().get(index);
            long nodeId = ++id;
            List<String> predecessors = index == 0
                ? List.of(plan.barrier().key())
                : List.of(plan.consumes().get(index - 1).key());
            List<Long> successors = index == plan.consumes().size() - 1
                ? List.of() : List.of(nodeId + 1);
            nodes.add(serial(nodeId, plan, consume, predecessors, successors));
            order.add(nodeId);
            bodies.put(consume.key(), consume.body());
            ownerKeys.add(consume.key());
        }
        List<Long> ready = new ArrayList<>();
        for (JobGraph.Node node : nodes) {
            if (node.predecessors().isEmpty()) {
                ready.add(node.nodeId());
            }
        }
        JobGraph graph = new JobGraph(plan.tick(), plan.planSequence(), plan.worldSetGeneration(),
            nodes, order, ready, List.of(), Math.max(1, nodes.size()), 0);
        Consumer<ExecutionCohort> installer = ownerCleanup == null ? null : cohort ->
            cohort.onComplete(() -> {
                try {
                    ownerDispatch.accept(() -> {
                        try {
                            ownerCleanup.run();
                        } catch (Throwable failure) {
                            if (cleanupFailure != null) {
                                cleanupFailure.accept(failure);
                            }
                        }
                    });
                } catch (RuntimeException | Error refused) {
                    // A refused enqueue is also a cleanup failure: the parent must keep the right.
                    if (cleanupFailure != null) {
                        cleanupFailure.accept(refused);
                    }
                }
            });
        return executor.executeUpdateMixed(plan.updateKey(), graph, bodies, ownerKeys,
            ownerDispatch, plan.deadlineNanos(), installer);
    }

    private static JobGraph.Node parallel(long id, Plan plan, Stage stage, List<String> predecessors,
                                          List<Long> successors) {
        return new JobGraph.Node(id, stage.key(), id, plan.worldId(), "entity", 0, predecessors,
            successors, 0, "", "", stage.reads(), stage.writes(), stage.owners(), ShareClass.ENTITY,
            JobDeclaration.SiteClass.PARALLEL, 0, 1, false, stage.seat(), null,
            stage.logicalUpdateOrdinal());
    }

    private static JobGraph.Node serial(long id, Plan plan, Stage stage, List<String> predecessors,
                                        List<Long> successors) {
        return new JobGraph.Node(id, stage.key(), id, plan.worldId(), "entity", 0, predecessors,
            successors, 0, "", "", stage.reads(), stage.writes(), stage.owners(), ShareClass.ENTITY,
            JobDeclaration.SiteClass.SERIAL, 0, 1, false, stage.seat(), null,
            stage.logicalUpdateOrdinal());
    }
}
