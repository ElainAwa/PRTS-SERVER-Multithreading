/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.generic;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.jobs.WorkAccount;
import io.izzel.arclight.common.prts.support.PrtsCpuClock;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Domain-neutral executor: one body per JobGraph node, supplied by the owner of that domain. A
 * node is submitted only after all of its true predecessors reached their terminal point.
 *
 * <p>The executor also owns the execution end of a {@link WorkAccount}: it seats every node, moves
 * its pending sub-bucket while it is submitted and running, meters its wall and cpu time and closes
 * it when the node ends. A deadline overload checks the monotonic deadline before every submission
 * and expires what can no longer be submitted; the serial entry keeps one body in flight, walks the
 * frozen graph order and stops waiting at the deadline instead of blocking on the running body. The
 * update entry adds a per-key flight gate: one graph per update key is in flight and a second call
 * with the same key is refused before any body runs. */
public final class GenericJobExecutor {

    private final WorkerPool pool;
    private final JobExecutionContext context;
    private final JobMetering metering;
    private final WorkAccount account;
    private final Map<String, Boolean> updateFlights = new ConcurrentHashMap<>();

    public GenericJobExecutor(WorkerPool pool) {
        this(pool, null, null, null);
    }

    public GenericJobExecutor(WorkerPool pool, JobExecutionContext context) {
        this(pool, context, null, null);
    }

    public GenericJobExecutor(WorkerPool pool, JobExecutionContext context, JobMetering metering) {
        this(pool, context, metering, null);
    }

    /** Opens an executor with an optional work account that receives the execution side of the
     * cohort: seats, pending sub-buckets, per-unit metering and terminal closures. */
    public GenericJobExecutor(WorkerPool pool, JobExecutionContext context, JobMetering metering,
                              WorkAccount account) {
        this.pool = pool;
        this.context = context;
        this.metering = metering;
        this.account = account;
    }

    /** The declared queue bound of the backing worker pool, or zero when no pool is attached. */
    public int poolQueueCap() {
        return pool == null ? 0 : pool.spec().queueCap();
    }

    /** One accepted graph execution: all node handles, including nodes not submitted yet. */
    public record Execution(ExecutionCohort cohort, List<WorkerPool.GenericHandle> handles) {
        public Execution {
            handles = List.copyOf(handles);
        }
    }

    /** Compatibility entry point: returns the handles of the accepted cohort. */
    public List<WorkerPool.GenericHandle> execute(JobGraph graph, Map<String, Runnable> bodies) {
        return executeCohort(graph, bodies).handles();
    }

    /** Compatibility entry point with a monotonic deadline; zero means no deadline. */
    public List<WorkerPool.GenericHandle> execute(JobGraph graph, Map<String, Runnable> bodies,
                                                  long deadlineNanos) {
        return executeCohort(graph, bodies, deadlineNanos).handles();
    }

    /**
     * Starts one graph execution and returns its cohort immediately. Roots are submitted here;
     * successors are submitted by their last completed predecessor, never by the caller thread.
     */
    public Execution executeCohort(JobGraph graph, Map<String, Runnable> bodies) {
        return executeCohort(graph, bodies, 0L, null);
    }

    /**
     * Starts one graph execution with an absolute monotonic deadline. The deadline is checked before
     * every submission of a root or successor; a node that cannot be submitted expires with the tick
     * budget code and its successors are cancelled without ever running. Zero means no deadline.
     */
    public Execution executeCohort(JobGraph graph, Map<String, Runnable> bodies, long deadlineNanos) {
        return executeCohort(graph, bodies, deadlineNanos, null);
    }

    /**
     * Starts one graph execution and installs the caller's observers on the cohort before any node
     * can be submitted, so a settlement they register cannot miss a node. Null is the plain entry.
     */
    public Execution executeCohort(JobGraph graph, Map<String, Runnable> bodies, long deadlineNanos,
                                   Consumer<ExecutionCohort> installer) {
        validate(graph, bodies);
        return start(graph, bodies, deadlineNanos, null, installer);
    }

    /**
     * Starts one graph execution under a per-key flight gate. If the same key is already in flight,
     * the call is refused before any body runs: every node is REJECTED and the attached account
     * closes it as REJECTED_BEFORE_EFFECT. The gate is released when the cohort is terminal, for an
     * empty graph immediately, and when the call fails to start at all.
     */
    public Execution executeUpdate(String updateKey, JobGraph graph, Map<String, Runnable> bodies) {
        return executeUpdate(updateKey, graph, bodies, 0L);
    }

    /** The deadline form of {@link #executeUpdate(String, JobGraph, Map)}. */
    public Execution executeUpdate(String updateKey, JobGraph graph, Map<String, Runnable> bodies,
                                   long deadlineNanos) {
        if (updateKey == null || updateKey.isEmpty()) {
            throw new IllegalArgumentException("update key");
        }
        if (graph == null) {
            throw new IllegalArgumentException("graph");
        }
        if (bodies == null) {
            throw new IllegalArgumentException("bodies");
        }
        if (updateFlights.putIfAbsent(updateKey, Boolean.TRUE) != null) {
            return refuseUpdate(graph);
        }
        try {
            validate(graph, bodies);
            return start(graph, bodies, deadlineNanos, updateKey, null);
        } catch (RuntimeException | Error failure) {
            updateFlights.remove(updateKey);
            throw failure;
        }
    }

    /** The owner-execution route of one mixed execution: the exact keys whose bodies run on the
     * owner's thread, and the dispatch that enqueues them there. A key outside the set, including a
     * SERIAL node, keeps the shared-pool path, so existing SERIAL users are unaffected. */
    private record Route(java.util.Set<String> ownerKeys, Consumer<Runnable> ownerDispatch) {
    }

    /**
     * Starts one graph execution that runs an explicit set of node keys on the owner's thread. The
     * caller holds the key set for this execution only; every other node, including SERIAL nodes
     * outside the set, runs on the shared pool as before. The owner dispatch is a real scheduling
     * hand-off (for example an existing host task queue), not a second queue owned here.
     */
    public Execution executeMixed(JobGraph graph, Map<String, Runnable> bodies,
                                  java.util.Set<String> ownerKeys, Consumer<Runnable> ownerDispatch,
                                  long deadlineNanos) {
        return executeMixed(graph, bodies, ownerKeys, ownerDispatch, deadlineNanos, null);
    }

    /** The installer form: the caller registers settlement observers before any node can run, so a
     * per-node resource release cannot miss a node that settles early. */
    public Execution executeMixed(JobGraph graph, Map<String, Runnable> bodies,
                                  java.util.Set<String> ownerKeys, Consumer<Runnable> ownerDispatch,
                                  long deadlineNanos, Consumer<ExecutionCohort> installer) {
        if (ownerKeys == null || ownerDispatch == null) {
            throw new IllegalArgumentException("mixed dispatch needs an owner key set and dispatch");
        }
        validate(graph, bodies);
        validateOwnerKeys(graph, ownerKeys);
        return start(graph, bodies, deadlineNanos, null, installer,
            new Route(java.util.Set.copyOf(ownerKeys), ownerDispatch));
    }

    /** The per-key flight form of {@link #executeMixed}. */
    public Execution executeUpdateMixed(String updateKey, JobGraph graph,
                                        Map<String, Runnable> bodies,
                                        java.util.Set<String> ownerKeys,
                                        Consumer<Runnable> ownerDispatch, long deadlineNanos) {
        return executeUpdateMixed(updateKey, graph, bodies, ownerKeys, ownerDispatch, deadlineNanos,
            null);
    }

    /** The installer form of {@link #executeUpdateMixed(String, JobGraph, Map, java.util.Set,
     * Consumer, long)}. */
    public Execution executeUpdateMixed(String updateKey, JobGraph graph,
                                        Map<String, Runnable> bodies,
                                        java.util.Set<String> ownerKeys,
                                        Consumer<Runnable> ownerDispatch, long deadlineNanos,
                                        Consumer<ExecutionCohort> installer) {
        if (updateKey == null || updateKey.isEmpty()) {
            throw new IllegalArgumentException("update key");
        }
        if (ownerKeys == null || ownerDispatch == null) {
            throw new IllegalArgumentException("mixed dispatch needs an owner key set and dispatch");
        }
        if (graph == null || bodies == null) {
            throw new IllegalArgumentException("graph and bodies");
        }
        Route route = new Route(java.util.Set.copyOf(ownerKeys), ownerDispatch);
        if (updateFlights.putIfAbsent(updateKey, Boolean.TRUE) != null) {
            return refuseUpdate(graph);
        }
        try {
            validate(graph, bodies);
            validateOwnerKeys(graph, ownerKeys);
            return start(graph, bodies, deadlineNanos, updateKey, installer, route);
        } catch (RuntimeException | Error failure) {
            updateFlights.remove(updateKey);
            throw failure;
        }
    }

    /** An explicit owner key must name a SERIAL node: a missing key or a PARALLEL key cannot be
     * silently run on the pool (that would drop an owner-thread requirement the caller declared). */
    private static void validateOwnerKeys(JobGraph graph, java.util.Set<String> ownerKeys) {
        java.util.Map<String, JobGraph.Node> byKey = new java.util.HashMap<>();
        for (JobGraph.Node node : graph.nodes()) {
            byKey.put(node.key(), node);
        }
        for (String key : ownerKeys) {
            JobGraph.Node node = byKey.get(key);
            if (node == null) {
                throw new IllegalArgumentException("owner key is not a graph node: " + key);
            }
            if (node.siteClass() != JobDeclaration.SiteClass.SERIAL) {
                throw new IllegalArgumentException("owner key is not a SERIAL node: " + key);
            }
        }
    }

    /** Compatibility entry point: walks the frozen graph order with one body in flight. */
    public Execution executeSerial(JobGraph graph, Map<String, Runnable> bodies) {
        return executeSerial(graph, bodies, 0L);
    }

    /**
     * Walks the frozen graph order with one body in flight and the same predecessor gate as the
     * parallel path. A node whose predecessor did not finish done is cancelled, and a deadline that
     * passed before its turn expires it with the tick budget code. With a deadline the caller stops
     * waiting when it passes: the running node stays RUNNING with its future pending, every node
     * that did not start expires, and the call returns without waiting for the body. The caller
     * waits for each node, so this entry is not meant to run on a worker thread.
     */
    public Execution executeSerial(JobGraph graph, Map<String, Runnable> bodies, long deadlineNanos) {
        validate(graph, bodies);
        Map<String, Runnable> bodyView = Map.copyOf(bodies);
        ExecutionCohort cohort = new ExecutionCohort(graph);
        installSettlement(cohort);
        seedAccount(cohort);
        for (long nodeId : graph.order()) {
            JobGraph.Node node = cohort.node(nodeId);
            if (node == null) continue;
            String key = node.key();
            if (expired(deadlineNanos)) {
                cohort.expire(key);
                continue;
            }
            if (!predecessorsDone(cohort, node)) {
                if (predecessorExpired(cohort, node)) {
                    cohort.expire(key);
                } else {
                    cohort.cancel(key);
                }
                continue;
            }
            ExecutionCohort.State state = cohort.state(key);
            if (state != ExecutionCohort.State.PENDING && state != ExecutionCohort.State.READY) {
                continue;
            }
            cohort.markReady(key);
            if (account != null) account.markReady(key);
            Runnable body = bodyView.get(key);
            if (body == null) {
                cohort.markRejected(key);
                continue;
            }
            WorkerPool.GenericHandle handle = pool.submitGeneric(
                token -> run(cohort, node, body), cohort.token(key));
            if (handle == null) {
                cohort.markRejected(key);
                continue;
            }
            cohort.markAccepted(key);
            cohort.registerWorkerHandle(key, handle);
            if (awaitNode(handle, deadlineNanos)) {
                expireUnfinished(cohort);
                return new Execution(cohort, cohort.handles());
            }
        }
        for (JobGraph.Node node : graph.nodes()) {
            if (!isTerminal(cohort.state(node.key()))) {
                cohort.cancel(node.key());
            }
        }
        if (account != null) {
            account.settle();
        }
        return new Execution(cohort, cohort.handles());
    }

    private Execution start(JobGraph graph, Map<String, Runnable> bodies, long deadlineNanos,
                            String updateKey, Consumer<ExecutionCohort> installer) {
        return start(graph, bodies, deadlineNanos, updateKey, installer, null);
    }

    private Execution start(JobGraph graph, Map<String, Runnable> bodies, long deadlineNanos,
                            String updateKey, Consumer<ExecutionCohort> installer, Route route) {
        Map<String, Runnable> bodyView = Map.copyOf(bodies);
        ExecutionCohort cohort = new ExecutionCohort(graph);
        if (updateKey != null) {
            cohort.onComplete(() -> updateFlights.remove(updateKey));
        }
        seedAccount(cohort);
        if (installer != null) {
            installer.accept(cohort);
        }
        Map<String, AtomicInteger> remaining = new ConcurrentHashMap<>();
        for (JobGraph.Node node : graph.nodes()) {
            remaining.put(node.key(), new AtomicInteger(node.predecessors().size()));
        }
        java.util.Set<String> released = ConcurrentHashMap.newKeySet();
        java.util.Set<String> waitingWorkers = ConcurrentHashMap.newKeySet();
        installSettlement(cohort, remaining, bodyView, deadlineNanos, released, waitingWorkers,
            route);
        for (JobGraph.Node node : graph.nodes()) {
            String key = node.key();
            cohort.handle(key).future().whenComplete((ignored, error) -> {
                if (error != null) {
                    completed(cohort, remaining, key, bodyView, deadlineNanos, released,
                        waitingWorkers, route);
                }
            });
        }
        for (long nodeId : graph.ready()) {
            JobGraph.Node node = cohort.node(nodeId);
            if (node != null) {
                submit(cohort, remaining, node.key(), bodyView, deadlineNanos, released,
                    waitingWorkers, route);
            }
        }
        if (graph.nodes().isEmpty() && account != null) {
            account.settle();
        }
        return new Execution(cohort, cohort.handles());
    }

    private Execution refuseUpdate(JobGraph graph) {
        ExecutionCohort cohort = new ExecutionCohort(graph);
        installSettlement(cohort);
        seedAccount(cohort);
        cohort.rejectAllBeforeEffect();
        if (account != null) {
            account.settle();
        }
        return new Execution(cohort, cohort.handles());
    }

    private void installSettlement(ExecutionCohort cohort) {
        if (account == null) return;
        cohort.onSettled(settlement -> {
            WorkAccount.Outcome outcome = outcomeOf(settlement.state());
            if (outcome == null) return;
            if (account.close(accountUnitId(cohort, settlement.key()), outcome,
                settlement.terminalCode())) {
                account.settle();
            }
        });
    }

    /** Registers the settlement observer of one execution: the business closure and, for a node that
     * reaches DONE through a resume, the one successor release. A node completed by its worker also
     * passes through {@link #completed}; the released set keeps the successors released exactly once. */
    private void installSettlement(ExecutionCohort cohort, Map<String, AtomicInteger> remaining,
                                   Map<String, Runnable> bodies, long deadlineNanos,
                                   java.util.Set<String> released,
                                   java.util.Set<String> waitingWorkers) {
        installSettlement(cohort, remaining, bodies, deadlineNanos, released, waitingWorkers, null);
    }

    private void installSettlement(ExecutionCohort cohort, Map<String, AtomicInteger> remaining,
                                   Map<String, Runnable> bodies, long deadlineNanos,
                                   java.util.Set<String> released,
                                   java.util.Set<String> waitingWorkers, Route route) {
        cohort.onSettled(settlement -> {
            if (account != null) {
                WorkAccount.Outcome outcome = outcomeOf(settlement.state());
                if (outcome != null && account.close(accountUnitId(cohort, settlement.key()),
                    outcome, settlement.terminalCode())) {
                    account.settle();
                }
            }
            if (remaining != null && waitingWorkers.contains(settlement.key())) {
                JobGraph.Node node = cohort.nodeByKey(settlement.key());
                if (settlement.state() == ExecutionCohort.State.DONE) {
                    releaseSuccessors(cohort, remaining, bodies, deadlineNanos, released,
                        waitingWorkers, node, route);
                } else if (outcomeOf(settlement.state()) != null && node != null) {
                    cascade(cohort, node, settlement.key());
                }
            }
        });
    }

    private void completed(ExecutionCohort cohort, Map<String, AtomicInteger> remaining, String key,
                           Map<String, Runnable> bodies, long deadlineNanos,
                           java.util.Set<String> released,
                           java.util.Set<String> waitingWorkers, Route route) {
        JobGraph.Node node = cohort.nodeByKey(key);
        if (node == null) return;
        ExecutionCohort.State state = cohort.state(key);
        if (state == ExecutionCohort.State.WAITING || state == ExecutionCohort.State.RUNNING) {
            // The capability provider owns the terminal state; the resume settlement releases the
            // successors and this completion is not a business completion of the node.
            waitingWorkers.add(key);
            // A provider can settle between the state read and registration of this worker exit.
            state = cohort.state(key);
            if (state == ExecutionCohort.State.WAITING || state == ExecutionCohort.State.RUNNING) {
                return;
            }
        }
        if (state != ExecutionCohort.State.DONE) {
            cascade(cohort, node, key);
            return;
        }
        releaseSuccessors(cohort, remaining, bodies, deadlineNanos, released, waitingWorkers,
            node, route);
    }

    private void releaseSuccessors(ExecutionCohort cohort, Map<String, AtomicInteger> remaining,
                                   Map<String, Runnable> bodies, long deadlineNanos,
                                   java.util.Set<String> released,
                                   java.util.Set<String> waitingWorkers, JobGraph.Node node,
                                   Route route) {
        if (node == null || released == null || !released.add(node.key())) {
            return;
        }
        for (Long successor : node.successors()) {
            JobGraph.Node next = cohort.node(successor);
            if (next == null) continue;
            AtomicInteger count = remaining.get(next.key());
            if (count != null && count.decrementAndGet() == 0) {
                submit(cohort, remaining, next.key(), bodies, deadlineNanos, released,
                    waitingWorkers, route);
            }
        }
    }

    private void cascade(ExecutionCohort cohort, JobGraph.Node node, String key) {
        boolean expired = RejectCode.TICK_BUDGET_EXHAUSTED.text().equals(cohort.terminalCode(key));
        for (Long successor : node.successors()) {
            JobGraph.Node next = cohort.node(successor);
            if (next == null) continue;
            if (expired) {
                cohort.expire(next.key());
            } else {
                cohort.cancel(next.key());
            }
        }
    }

    private void submit(ExecutionCohort cohort, Map<String, AtomicInteger> remaining, String key,
                        Map<String, Runnable> bodies, long deadlineNanos,
                        java.util.Set<String> released,
                        java.util.Set<String> waitingWorkers, Route route) {
        JobGraph.Node node = cohort.nodeByKey(key);
        if (node == null) return;
        ExecutionCohort.State state = cohort.state(key);
        if (state != ExecutionCohort.State.PENDING && state != ExecutionCohort.State.READY) return;
        if (expired(deadlineNanos)) {
            cohort.expire(key);
            return;
        }
        cohort.markReady(key);
        if (account != null) account.markReady(accountUnitId(cohort, key));
        Runnable body = bodies.get(key);
        if (body == null) {
            cohort.markRejected(key);
            return;
        }
        if (route != null && node.siteClass() == JobDeclaration.SiteClass.SERIAL
            && route.ownerKeys().contains(key)) {
            // The owning thread runs this node's body; the pool never sees it. Its own return feeds
            // the same completion path a worker exit feeds, so successor release is identical and a
            // WAIT_RESULT body keeps the node WAITING until the provider resumes it.
            cohort.markAccepted(key);
            try {
                route.ownerDispatch().accept(() -> {
                    run(cohort, node, body);
                    completed(cohort, remaining, key, bodies, deadlineNanos, released,
                        waitingWorkers, route);
                });
            } catch (RuntimeException | Error refused) {
                // The owner dispatcher contract is an enqueue, so a throw before it accepts the task
                // means the body never ran: only a still-READY node is a clean pre-effect rejection.
                // An inline dispatcher that ran the body before throwing leaves the node WAITING
                // (provider owes the continuation) or terminal; rejecting that would misclassify a
                // possible effect as no-effect, so it is left for its owner to settle.
                if (cohort.state(key) == ExecutionCohort.State.READY) {
                    cohort.markRejected(key);
                    // A rejected owner root with successors must still reach every dependent: the
                    // rejection settles this node and the account hook closes its unit, and the
                    // cascade gives each successor its real terminal instead of leaving it hanging.
                    cascade(cohort, node, key);
                }
                return;
            }
            return;
        }
        WorkerPool.GenericHandle handle;
        try {
            handle = pool.submitGeneric(token -> run(cohort, node, body), cohort.token(key),
                () -> completed(cohort, remaining, key, bodies, deadlineNanos, released,
                    waitingWorkers, route));
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            cohort.markRejected(key);
            return;
        }
        if (handle == null) {
            cohort.markRejected(key);
            return;
        }
        cohort.markAccepted(key);
        cohort.registerWorkerHandle(key, handle);
    }

    private void run(ExecutionCohort cohort, JobGraph.Node node, Runnable body) {
        if (!cohort.markStarted(node.key())) return;
        if (account != null) account.markRunning(accountUnitId(cohort, node.key()));
        boolean meterCpu = metering != null || account != null;
        long wallStarted = System.nanoTime();
        long cpuStarted = meterCpu ? PrtsCpuClock.now() : -1L;
        Throwable failure = null;
        try {
            body.run();
        } catch (Throwable t) {
            failure = t;
        }
        double wallMs = (System.nanoTime() - wallStarted) / 1_000_000.0;
        double cpuMs = meterCpu ? cpuMillis(cpuStarted) : 0.0;
        if (account != null) account.meter(accountUnitId(cohort, node.key()), wallMs, cpuMs);
        boolean chargeFailed = false;
        try {
            if (context != null) chargeFailed = !context.charge(wallMs);
            if (metering != null) metering.charge(node.worldId(), node.domainId(), wallMs, cpuMs);
        } catch (Throwable t) {
            chargeFailed = true;
            if (failure == null) failure = t;
        }
        if (failure == null && account != null
            && account.bucket(accountUnitId(cohort, node.key()))
                == WorkAccount.Bucket.WAIT_RESULT) {
            // The body handed the unit to a capability provider: the asynchronous completion owns
            // the terminal state, so returning from body.run is not DONE.
            cohort.markWaiting(node.key());
            return;
        }
        cohort.markOutcome(node.key(), failure, chargeFailed);
    }

    private static boolean awaitNode(WorkerPool.GenericHandle handle, long deadlineNanos) {
        try {
            if (deadlineNanos == 0L) {
                handle.future().join();
                return false;
            }
            long remaining = deadlineNanos - System.nanoTime();
            if (remaining <= 0L) {
                return true;
            }
            handle.future().get(remaining, TimeUnit.NANOSECONDS);
            return false;
        } catch (TimeoutException e) {
            return true;
        } catch (CancellationException | ExecutionException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        } catch (CompletionException e) {
            return false;
        }
    }

    private static void expireUnfinished(ExecutionCohort cohort) {
        for (long nodeId : cohort.graph().order()) {
            JobGraph.Node node = cohort.node(nodeId);
            if (node != null) {
                cohort.expire(node.key());
            }
        }
    }

    private void seedAccount(ExecutionCohort cohort) {
        if (account == null) return;
        JobGraph graph = cohort.graph();
        for (JobGraph.Node node : graph.nodes()) {
            String unitId = WorkAccount.unitId(node.key(), node.logicalUpdateOrdinal());
            account.offerSeated(new WorkAccount.Unit(unitId, node.key(), node.worldId(),
                node.domainId()), graph.planSequence(), graph.tickIndex(), node.position());
        }
    }

    /** The one unit identity of a node: its key joined with the declared logical update ordinal. */
    private static String accountUnitId(ExecutionCohort cohort, String key) {
        JobGraph.Node node = cohort.nodeByKey(key);
        return WorkAccount.unitId(key, node == null ? 0L : node.logicalUpdateOrdinal());
    }

    /** Runs one body as its own unit without a cohort. A node with no predecessors needs neither a
     * graph order nor a settlement table: the seat is seeded, the body is submitted and the account
     * is closed with the outcome a one-node cohort would settle. */
    public WorkerPool.GenericHandle executeSingle(JobGraph.Node node, long tickIndex,
                                                  long planSequence, Runnable body) {
        if (node == null || body == null) {
            throw new IllegalArgumentException("a single body needs a node and a body");
        }
        if (!node.predecessors().isEmpty() || !node.successors().isEmpty()) {
            throw new IllegalArgumentException("a connected node needs a cohort execution");
        }
        String unitId = WorkAccount.unitId(node.key(), node.logicalUpdateOrdinal());
        WorkAccount.Handle accountHandle = account == null ? null
            : account.offerSeatedReady(new WorkAccount.Unit(unitId, node.key(), node.worldId(),
                node.domainId()), planSequence, tickIndex, node.position());
        AtomicBoolean effectPossible = new AtomicBoolean();
        AtomicBoolean cancelled = new AtomicBoolean();
        GenericCancel token = new GenericCancel() {
            @Override
            public boolean cancelled() {
                return cancelled.get();
            }

            @Override
            public boolean cancel() {
                return cancelled.compareAndSet(false, true);
            }

            @Override
            public void markEffectPossible() {
                effectPossible.set(true);
            }

            @Override
            public boolean effectPossible() {
                return effectPossible.get();
            }
        };
        WorkerPool.GenericHandle handle = pool.submitGeneric(
            ignored -> runSingle(node, unitId, accountHandle, body, effectPossible), token);
        if (handle == null && account != null) {
            if (accountHandle != null) {
                account.finishSingle(accountHandle, 0.0, 0.0, true,
                    WorkAccount.Outcome.REJECTED_BEFORE_EFFECT,
                    RejectCode.QUEUE_CAP_EXCEEDED.text());
            } else if (account.close(unitId, WorkAccount.Outcome.REJECTED_BEFORE_EFFECT,
                RejectCode.QUEUE_CAP_EXCEEDED.text())) {
                account.settle();
            }
        }
        return handle;
    }

    private void runSingle(JobGraph.Node node, String unitId, WorkAccount.Handle accountHandle,
                           Runnable body, AtomicBoolean effectPossible) {
        if (account != null) {
            if (accountHandle != null) {
                account.markRunning(accountHandle);
            } else {
                account.markRunning(unitId);
            }
        }
        boolean meterCpu = metering != null || account != null;
        long wallStarted = System.nanoTime();
        long cpuStarted = meterCpu ? PrtsCpuClock.now() : -1L;
        Throwable failure = null;
        try {
            body.run();
        } catch (Throwable t) {
            failure = t;
        }
        double wallMs = (System.nanoTime() - wallStarted) / 1_000_000.0;
        double cpuMs = meterCpu ? cpuMillis(cpuStarted) : 0.0;
        boolean chargeFailed = false;
        try {
            if (context != null) chargeFailed = !context.charge(wallMs);
            if (metering != null) metering.charge(node.worldId(), node.domainId(), wallMs, cpuMs);
        } catch (Throwable t) {
            chargeFailed = true;
            if (failure == null) failure = t;
        }
        if (account == null) {
            if (failure != null) {
                throw singleFailure(failure);
            }
            return;
        }
        WorkAccount.Outcome outcome;
        String code;
        if (failure != null) {
            outcome = effectPossible.get() ? WorkAccount.Outcome.PARTIAL_FAULT
                : WorkAccount.Outcome.FAULT;
            code = RejectCode.PROGRESS_UNOBSERVED.text();
        } else if (chargeFailed) {
            outcome = WorkAccount.Outcome.PARTIAL_FAULT;
            code = RejectCode.QUOTA_EXCEEDED.text();
        } else {
            outcome = WorkAccount.Outcome.DONE;
            code = "";
        }
        if (accountHandle != null) {
            account.finishSingle(accountHandle, wallMs, cpuMs, failure != null, outcome, code);
        } else {
            account.meter(unitId, wallMs, cpuMs);
            if (failure == null && account.bucket(unitId) == WorkAccount.Bucket.WAIT_RESULT) {
                return;
            }
            if (account.close(unitId, outcome, code)) {
                account.settle();
            }
        }
        if (failure != null) {
            throw singleFailure(failure);
        }
    }

    private static RuntimeException singleFailure(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        return failure instanceof RuntimeException runtime ? runtime
            : new java.util.concurrent.CompletionException(failure);
    }

    private static WorkAccount.Outcome outcomeOf(ExecutionCohort.State state) {
        if (state == null) return null;
        return switch (state) {
            case DONE -> WorkAccount.Outcome.DONE;
            case FAILED -> WorkAccount.Outcome.FAULT;
            case FAILED_AFTER_EFFECT -> WorkAccount.Outcome.PARTIAL_FAULT;
            case CANCELLED -> WorkAccount.Outcome.CANCELLED_NO_EFFECT;
            case CANCELLED_AFTER_EFFECT -> WorkAccount.Outcome.PARTIAL_FAULT;
            case REJECTED -> WorkAccount.Outcome.REJECTED_BEFORE_EFFECT;
            case PENDING, READY, RUNNING, WAITING -> null;
        };
    }

    private static boolean predecessorsDone(ExecutionCohort cohort, JobGraph.Node node) {
        for (String predecessor : node.predecessors()) {
            if (cohort.state(predecessor) != ExecutionCohort.State.DONE) {
                return false;
            }
        }
        return true;
    }

    private static boolean predecessorExpired(ExecutionCohort cohort, JobGraph.Node node) {
        for (String predecessor : node.predecessors()) {
            if (RejectCode.TICK_BUDGET_EXHAUSTED.text().equals(cohort.terminalCode(predecessor))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTerminal(ExecutionCohort.State state) {
        return state == ExecutionCohort.State.DONE || state == ExecutionCohort.State.FAILED
            || state == ExecutionCohort.State.FAILED_AFTER_EFFECT
            || state == ExecutionCohort.State.CANCELLED
            || state == ExecutionCohort.State.CANCELLED_AFTER_EFFECT
            || state == ExecutionCohort.State.REJECTED;
    }

    private static boolean expired(long deadlineNanos) {
        return deadlineNanos != 0L && System.nanoTime() - deadlineNanos >= 0L;
    }

    private static double cpuMillis(long cpuStartedNanos) {
        long used = PrtsCpuClock.since(cpuStartedNanos);
        return used < 0L ? 0.0 : used / 1_000_000.0;
    }

    private void validate(JobGraph graph, Map<String, Runnable> bodies) {
        if (graph == null) throw new IllegalArgumentException("graph");
        if (bodies == null) throw new IllegalArgumentException("bodies");
        for (JobGraph.Node node : graph.nodes()) {
            if (!bodies.containsKey(node.key())) {
                throw new RejectedExecutionException("no body for job " + node.key());
            }
            if (context != null) validate(node);
        }
        if (context != null && context.exhausted()) {
            throw new RejectedExecutionException("share budget exhausted");
        }
    }

    private void validate(JobGraph.Node node) {
        for (JobDeclaration.DomainRef ref : node.readSet()) {
            if (!context.allowsRead(ref.domainId())) {
                throw new RejectedExecutionException("read not declared: " + ref.key());
            }
        }
        for (JobDeclaration.DomainRef ref : node.writeSet()) {
            if (!context.allowsWrite(ref.domainId())) {
                throw new RejectedExecutionException("write not declared: " + ref.key());
            }
        }
        for (JobDeclaration.OwnerDemand demand : node.ownerDemands()) {
            if (!context.allowsOwner(demand.domainId())) {
                throw new RejectedExecutionException("owner not declared: " + demand.domainId());
            }
        }
    }
}
