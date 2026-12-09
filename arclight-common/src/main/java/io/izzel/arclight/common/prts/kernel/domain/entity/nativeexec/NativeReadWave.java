/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec;

import io.izzel.arclight.common.prts.kernel.domain.entity.EntityRowIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.program.LiveRowSnapshot;
import io.izzel.arclight.common.prts.kernel.domain.entity.program.ReadPermit;
import io.izzel.arclight.common.prts.kernel.domain.entity.program.ReadScope;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** One read wave of the native entity program: it opens a read scope, issues one permit per row,
 * runs each row's single read node on the calling thread or on the pool, and closes into a witness.
 * The host pumps nothing while the wave is open, so a node that asks for a host service is refused by
 * the guard instead of waiting; a node that never answered is refused at close, never skipped. */
public final class NativeReadWave<R> {

    /** One row's read node: a pure read of the frozen state that answers the row's output. */
    @FunctionalInterface
    public interface NativeRead<R> {

        R read();
    }

    /** The pool side of a wave: null means the task was refused before it ran. */
    @FunctionalInterface
    public interface Dispatch {

        CompletableFuture<Void> submit(Runnable task);
    }

    /** What one closed wave witnessed: its permits, the slots that answered and every refusal. */
    public record Witness(long waveId, int issued, int ready, int refused, int foreignWrites, int denied,
                          Map<String, String> refusals) {

        public Witness {
            refusals = Map.copyOf(refusals);
        }

        public boolean clean() {
            return refused == 0 && foreignWrites == 0;
        }
    }

    private final NativeEntityPhase.Mode mode;
    private final long waveId;
    private final long tick;
    private final Set<ReadPermit.FieldGroup> groups;
    private final ReadScope scope;
    private final Dispatch dispatch;
    private final long deadlineNanos;
    private final Map<String, NativeRowProgram<R>> programs = new LinkedHashMap<>();
    private boolean ran;
    /** Set once the deadline is missed: a late node must refuse, never stage into a later tick. */
    private volatile boolean timedOut;
    /** Tasks that started but have not returned; the scope closes only after the last one exits. */
    private final AtomicInteger inFlight = new AtomicInteger();
    private volatile boolean closePending;
    /** The witness of a sealed read phase; the terminal {@link #witness} is published only after the
     * read leases the handoff did not transfer were released. */
    private volatile Witness sealedWitness;
    private volatile Witness witness;
    /** Invoked once by {@link #close()} after the leases of a physically exited wave were released. */
    private Runnable closeHook;
    /** Whether a write-wave handoff already transferred this wave's declared write domains. */
    private boolean handed;
    private io.izzel.arclight.common.prts.kernel.generic.ExecutionCohort execution;
    private final List<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.ReadLease> readLeases =
        new ArrayList<>();

    /** Holds actual resource reads until every physically running read has left the wave. */
    public synchronized void retainReadLease(
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.ReadLease lease) {
        if (ran || witness != null || sealedWitness != null) {
            throw new IllegalStateException("a read wave cannot replace its resource rights");
        }
        readLeases.add(Objects.requireNonNull(lease, "lease"));
    }

    private NativeReadWave(NativeEntityPhase.Mode mode, long waveId, long tick,
                           Set<ReadPermit.FieldGroup> groups, Dispatch dispatch,
                           long deadlineNanos) {
        this.mode = mode;
        this.waveId = waveId;
        this.tick = tick;
        this.groups = groups;
        this.scope = ReadScope.open(waveId, groups);
        this.dispatch = dispatch;
        this.deadlineNanos = deadlineNanos;
    }

    /** Opens one wave; a parallel wave needs its dispatch and an off mode has no wave at all. */
    public static <R> NativeReadWave<R> open(NativeEntityPhase.Mode mode, long waveId, long tick,
                                             Set<ReadPermit.FieldGroup> groups, Dispatch dispatch,
                                             long deadlineNanos) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(groups, "groups");
        if (mode == NativeEntityPhase.Mode.OFF) {
            throw new IllegalArgumentException("an off mode has no read wave");
        }
        if (groups.isEmpty()) {
            throw new IllegalArgumentException("a read wave declares at least one field group");
        }
        if (mode == NativeEntityPhase.Mode.PARALLEL && dispatch == null) {
            throw new IllegalArgumentException("a parallel read wave needs a dispatch");
        }
        return new NativeReadWave<>(mode, waveId, tick, Set.copyOf(groups), dispatch, deadlineNanos);
    }

    /** Issues one row's permit and read node; a row is issued once per wave. */
    public NativeRowProgram<R> issue(String rowKey, int seat, EntityRowIdentity identity,
                                     long objectGeneration, LiveRowSnapshot snapshot,
                                     NativeRead<R> action) {
        Objects.requireNonNull(rowKey, "rowKey");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(snapshot, "snapshot");
        if (ran) {
            throw new IllegalStateException("the read wave already ran");
        }
        if (programs.containsKey(rowKey)) {
            throw new IllegalArgumentException("a row is issued twice: " + rowKey);
        }
        if (!programs.isEmpty()) {
            EntityRowIdentity first = programs.values().iterator().next().identity();
            if (!first.worldId().equals(identity.worldId()) || first.worldEpoch() != identity.worldEpoch()) {
                throw new IllegalArgumentException("a native read wave belongs to one world incarnation");
            }
        }
        ReadPermit permit = scope.issue(new ReadPermit(identity, objectGeneration, 0L, groups, waveId,
            tick, tick));
        NativeRowProgram<R> program = new NativeRowProgram<>(rowKey, seat, identity, objectGeneration,
            snapshot, permit, action);
        programs.put(rowKey, program);
        return program;
    }

    /** Runs every issued node in issue order; a serial or shadow wave runs them on this thread, a
     * parallel one hands each to the pool and waits without pumping any host queue. */
    public void run() {
        run(null, 0L);
    }

    /** Runs against the exact frozen plan that owns the read seats. */
    public void run(io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
                    io.izzel.arclight.common.prts.kernel.plan.TickPlan plan) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(plan, "plan");
        if (plan.tickIndex() != tick) {
            throw new IllegalArgumentException("a native read wave belongs to another logical tick");
        }
        if (!programs.isEmpty()) {
            var commitOrder = plan.commitOrder();
            int commitSize = commitOrder.size();
            String singleWorld = null;
            int entityStart = -1;
            int entityCount = 0;
            boolean contiguousSingleWorld = true;
            for (int i = 0; i < commitSize; i++) {
                var seat = commitOrder.get(i);
                if ("entity".equals(seat.domainId())) {
                    if (singleWorld == null) {
                        singleWorld = seat.worldId();
                        entityStart = i;
                    } else if (!singleWorld.equals(seat.worldId())) {
                        contiguousSingleWorld = false;
                        break;
                    }
                    if (seat.position() != entityCount) {
                        contiguousSingleWorld = false;
                        break;
                    }
                    entityCount++;
                } else if (entityStart >= 0) {
                    contiguousSingleWorld = false;
                    break;
                }
            }
            if (contiguousSingleWorld && singleWorld != null) {
                for (NativeRowProgram<R> program : programs.values()) {
                    int pos = program.seat();
                    if (pos < 0 || pos >= entityCount
                        || !singleWorld.equals(program.identity().worldId())) {
                        throw new IllegalArgumentException(
                            "a native read seat is absent from its frozen plan");
                    }
                }
            } else {
                Map<String, it.unimi.dsi.fastutil.ints.IntOpenHashSet> seats = new LinkedHashMap<>();
                for (int i = 0; i < commitSize; i++) {
                    var seat = commitOrder.get(i);
                    if ("entity".equals(seat.domainId())) {
                        String w = seat.worldId();
                        it.unimi.dsi.fastutil.ints.IntOpenHashSet set = seats.get(w);
                        if (set == null) {
                            set = new it.unimi.dsi.fastutil.ints.IntOpenHashSet(
                                Math.max(16, commitSize));
                            seats.put(w, set);
                        }
                        set.add(seat.position());
                    }
                }
                for (NativeRowProgram<R> program : programs.values()) {
                    it.unimi.dsi.fastutil.ints.IntOpenHashSet set =
                        seats.get(program.identity().worldId());
                    if (set == null || !set.contains(program.seat())) {
                        throw new IllegalArgumentException(
                            "a native read seat is absent from its frozen plan");
                    }
                }
            }
        }
        run(executor, plan.planSequence(), plan.worldSetGeneration());
    }

    /** Runs real read nodes through the shared graph executor while retaining each row's frozen identity. */
    public void run(io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
                    long planSequence) {
        run(executor, planSequence, 0L);
    }

    private void run(io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
                     long planSequence, long worldSetGeneration) {
        if (ran) {
            throw new IllegalStateException("the read wave ran twice");
        }
        ran = true;
        if (mode != NativeEntityPhase.Mode.PARALLEL) {
            for (NativeRowProgram<R> program : programs.values()) {
                execute(program);
            }
            return;
        }
        long deadline = System.nanoTime() + deadlineNanos;
        List<NativeRowProgram<R>> allPrograms = new ArrayList<>(programs.values());
        if (allPrograms.isEmpty()) {
            return;
        }
        int chunkCap = executor == null ? allPrograms.size() : executor.poolQueueCap();
        if (chunkCap <= 0 || chunkCap >= allPrograms.size()) {
            runChunk(allPrograms, executor, planSequence, worldSetGeneration, deadline);
        } else {
            // Submit large waves in bounded chunks that fit the pool queue so 2048-8000 row waves
            // never fail with DISPATCH_REFUSED due to a single oversized cohort submission.
            for (int from = 0; from < allPrograms.size(); from += chunkCap) {
                int to = Math.min(allPrograms.size(), from + chunkCap);
                runChunk(allPrograms.subList(from, to), executor, planSequence, worldSetGeneration,
                    deadline);
            }
        }
    }

    private void runChunk(List<NativeRowProgram<R>> chunk,
                          io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
                          long planSequence, long worldSetGeneration, long deadline) {
        List<NativeRowProgram<R>> submitted = new ArrayList<>(chunk.size());
        List<CompletableFuture<Void>> futures = new ArrayList<>(chunk.size());
        Map<String, CompletableFuture<Void>> graphFutures = executor == null ? null
            : submitGraph(executor, planSequence, worldSetGeneration, chunk);
        for (NativeRowProgram<R> program : chunk) {
            CompletableFuture<Void> future;
            try {
                future = graphFutures == null ? dispatch.submit(() -> execute(program))
                    : graphFutures.get(program.rowKey());
            } catch (java.util.concurrent.RejectedExecutionException rejected) {
                program.refuse(NativeRowProgram.Refusal.DISPATCH_REFUSED);
                program.failure(rejected);
                program.clearAction();
                continue;
            }
            if (future == null) {
                program.refuse(NativeRowProgram.Refusal.DISPATCH_REFUSED);
                program.clearAction();
                continue;
            }
            submitted.add(program);
            futures.add(future);
        }
        if (futures.isEmpty()) {
            return;
        }
        CompletableFuture<Void> all = CompletableFuture.allOf(
            futures.toArray(new CompletableFuture<?>[0]));
        if (!all.isDone()) {
            long remaining = deadline - System.nanoTime();
            boolean timedOutNow = remaining <= 0L;
            if (!timedOutNow) {
                try {
                    all.get(remaining, java.util.concurrent.TimeUnit.NANOSECONDS);
                } catch (java.util.concurrent.TimeoutException expired) {
                    timedOutNow = true;
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    timedOutNow = true;
                } catch (java.util.concurrent.ExecutionException ignored) {
                    // Individual future failures are recorded per-row below.
                }
            }
            if (timedOutNow && !all.isDone()) {
                handleWaveTimeout(futures);
            }
        }
        for (int index = 0; index < futures.size(); index++) {
            CompletableFuture<Void> future = futures.get(index);
            if (!future.isDone()) {
                handleWaveTimeout(futures);
            }
            try {
                future.join();
            } catch (java.util.concurrent.CompletionException | java.util.concurrent.CancellationException failure) {
                NativeRowProgram<R> program = submitted.get(index);
                Throwable cause = failure instanceof java.util.concurrent.CompletionException
                    ? failure.getCause() : failure;
                program.refuse(cause instanceof java.util.concurrent.RejectedExecutionException
                    ? NativeRowProgram.Refusal.DISPATCH_REFUSED : NativeRowProgram.Refusal.ACTION_FAILED);
                program.failure(cause);
            }
        }
    }

    private void handleWaveTimeout(List<CompletableFuture<Void>> futures) {
        // A wave that misses its deadline still has to retire its lifecycle: cancel the
        // pending futures, refuse every open slot and close the read scope before the
        // exception leaves. A late node that still runs sees timedOut and refuses instead
        // of staging a value a later tick could bind.
        timedOut = true;
        if (execution != null) {
            for (var node : execution.graph().nodes()) {
                execution.expire(node.key());
            }
        }
        if (execution == null) {
            for (CompletableFuture<Void> pending : futures) {
                pending.cancel(false);
            }
        }
        // The deadline invalidates every slot of this wave, including one that answered
        // while the wave was already waiting: the write pump must not apply this wave.
        for (NativeRowProgram<R> program : programs.values()) {
            program.refuse(NativeRowProgram.Refusal.NOT_RUN);
        }
        NativeNeighborStage.clearWave(waveId);
        NativeGoalStage.clearWave(waveId);
        // Do not retire the read scope under a task that is still running: a task that
        // only notices the timeout after its read returns must lose its read right first.
        closePending = true;
        if (inFlight.get() == 0) {
            close();
        }
        throw new IllegalStateException("the read wave did not close before its deadline");
    }

    /** Supplies the owner-side continuation of one async wave: a barrier that owns seal/handoff and
     * the seat-ordered consumes that run after it. */
    public interface Continuation<R> {

        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeStageGraph.Stage barrier(
            java.util.List<NativeRowProgram<R>> reads);

        java.util.List<io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeStageGraph.Stage>
        consumes(java.util.List<NativeRowProgram<R>> reads);
    }

    /**
     * Starts this wave as the real read producer of a mixed stage graph: every issued read program
     * becomes one PARALLEL pool node, and the caller's barrier and consume stages become the SERIAL
     * owner successors that depend on those reads. This does not seal, wait or close the wave; the
     * owner services the barrier and consumes at its own point, and the caller's cleanup releases the
     * wave only after every node is terminal. It never blocks the calling thread.
     */
    public io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor.Execution asyncStart(
            io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor, String worldId,
            long worldEpoch, long planSequence, long worldSetGeneration, long deadlineNanos,
            Continuation<R> continuation, java.util.function.Consumer<Runnable> ownerDispatch,
            Runnable cleanup, java.util.function.Consumer<Throwable> cleanupFailure) {
        if (worldId == null || worldId.isEmpty()) {
            throw new IllegalArgumentException("an async wave needs its real world identity");
        }
        if (ran) {
            throw new IllegalStateException("the read wave ran twice");
        }
        if (mode != NativeEntityPhase.Mode.PARALLEL) {
            throw new IllegalStateException("only a parallel wave has an async producer");
        }
        java.util.Objects.requireNonNull(continuation, "continuation");
        ran = true;
        java.util.List<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef>
            readDomains = readDomains();
        java.util.List<NativeRowProgram<R>> issued = new java.util.ArrayList<>(programs.values());
        java.util.List<io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
            .NativeStageGraph.Stage> reads = new java.util.ArrayList<>(issued.size());
        for (NativeRowProgram<R> program : issued) {
            if (!worldId.equals(program.identity().worldId())) {
                throw new IllegalArgumentException("a read program belongs to another world");
            }
            reads.add(new io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                .NativeStageGraph.Stage("entity-read:" + waveId + ":" + program.rowKey(),
                program.seat(), readDomains, java.util.List.of(), java.util.List.of(), tick,
                () -> runReadProgram(program)));
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeStageGraph.Plan plan =
            new io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeStageGraph.Plan(
                "entity-wave:" + waveId + ":" + planSequence + ":" + tick + ":" + worldEpoch,
                worldId, worldEpoch, tick, planSequence, worldSetGeneration, deadlineNanos, reads,
                continuation.barrier(issued), continuation.consumes(issued));
        return io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeStageGraph.run(
            executor, plan, ownerDispatch, cleanup, cleanupFailure);
    }

    /**
     * Runs one read node. A refused row whose action actually failed becomes a failed graph node so
     * the parent account records the real failure instead of a clean DONE; a legitimate refusal (for
     * example a null plan that the write pump handles as a known fallback) keeps the node DONE and
     * only the write side falls back, never the whole wave.
     */
    private void runReadProgram(NativeRowProgram<R> program) {
        execute(program);
        if (program.state() == NativeRowProgram.State.REFUSED && program.failure() != null) {
            throw new IllegalStateException("native read action failed: " + program.rowKey(),
                program.failure());
        }
    }

    /** The real read domains this wave physically holds, from the retained read leases. */
    private java.util.List<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef>
    readDomains() {
        java.util.Set<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef> resources =
            new java.util.LinkedHashSet<>();
        for (var lease : readLeases) {
            for (var domain : lease.domains()) {
                resources.add(new io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef(
                    domain.worldId(), domain.domainId(), domain.level().ordinal()));
            }
        }
        return java.util.List.copyOf(resources);
    }

    private Map<String, CompletableFuture<Void>> submitGraph(
            io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor, long planSequence,
            long worldSetGeneration, List<NativeRowProgram<R>> chunk) {
        int count = chunk.size();
        List<io.izzel.arclight.common.prts.kernel.jobs.JobGraph.Node> nodes = new ArrayList<>(count);
        List<Long> order = new ArrayList<>(count);
        Map<String, Runnable> bodies = new LinkedHashMap<>(Math.max(16, count * 2));
        Map<String, String> keys = new LinkedHashMap<>(Math.max(16, count * 2));
        // Keep shared read leases wave-scoped in readLeases instead of cloning O(M) wave domains
        // onto each of O(N) nodes; each node declares its own row read ref in O(1).
        long id = 0L;
        for (NativeRowProgram<R> program : chunk) {
            String key = "entity-read:" + waveId + ":" + program.rowKey();
            long nodeId = ++id;
            List<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef> nodeReads =
                List.of(new io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef(
                    program.identity().worldId(), program.rowKey(),
                    io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT.ordinal()));
            nodes.add(new io.izzel.arclight.common.prts.kernel.jobs.JobGraph.Node(nodeId, key, nodeId,
                program.identity().worldId(), "entity", 0, List.of(), List.of(), 0, "", "",
                nodeReads, List.of(), List.of(),
                io.izzel.arclight.common.prts.kernel.shares.ShareClass.ENTITY,
                io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.SiteClass.PARALLEL,
                0, 1, false, program.seat(), tick));
            order.add(nodeId);
            bodies.put(key, () -> {
                execute(program);
                if (program.state() != NativeRowProgram.State.READY) {
                    throw new IllegalStateException("native read did not produce a permitted result: "
                        + program.rowKey(), program.failure());
                }
            });
            keys.put(program.rowKey(), key);
        }
        var graph = new io.izzel.arclight.common.prts.kernel.jobs.JobGraph(tick, planSequence, worldSetGeneration,
            nodes, order, order, List.of(), nodes.size(), 0);
        var submitted = executor.executeCohort(graph, bodies);
        execution = submitted.cohort();
        Map<String, CompletableFuture<Void>> answers = new LinkedHashMap<>(Math.max(16, count * 2));
        keys.forEach((row, key) -> answers.put(row, execution.handle(key).future()));
        return answers;
    }

    /** The identity of this wave; staging keys use it so a late node cannot reach a later tick. */
    public long waveId() {
        return waveId;
    }

    /** Seals the read phase: unsettled slots are refused, the permits retire and the witness is
     * fixed, while the read leases stay installed so a write-wave handoff can transfer the declared
     * write domains atomically. {@link #close()} is the terminal step that releases whatever reads
     * were not transferred. */
    public synchronized Witness sealReadPhase() {
        if (sealedWitness != null) {
            return sealedWitness;
        }
        if (inFlight.get() > 0) {
            // The last in-flight task closes the wave when it exits; the deadline already refused
            // every slot, so a caller must read the witness after the tasks have physically left.
            closePending = true;
            return null;
        }
        for (NativeRowProgram<R> program : programs.values()) {
            if (program.state() == NativeRowProgram.State.OPEN) {
                program.refuse(NativeRowProgram.Refusal.NOT_RUN);
            }
            program.clearAction();
        }
        if (timedOut) {
            NativeNeighborStage.clearWave(waveId);
            NativeGoalStage.clearWave(waveId);
        }
        ReadScope.Result result = scope.closeReadPhase();
        Map<String, String> refusals = new LinkedHashMap<>();
        int ready = 0;
        int refused = 0;
        for (NativeRowProgram<R> program : programs.values()) {
            if (program.state() == NativeRowProgram.State.READY) {
                ready++;
            } else {
                refused++;
                refusals.put(program.rowKey(),
                    program.refusal() == null ? "UNKNOWN" : program.refusal().name());
            }
        }
        sealedWitness = new Witness(waveId, programs.size(), ready, refused, result.foreignWrites(),
            result.refused(), refusals);
        return sealedWitness;
    }

    /** Transfers the wave's declared write domains into an exclusive retention after the read phase
     * was sealed. Never on a timed-out or still-running wave; all-or-nothing in the registry. */
    public synchronized io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention
    handoffToWriteWave(io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry,
                       List<io.izzel.arclight.common.prts.kernel.auth.OwnerToken> candidates) {
        if (handed || sealedWitness == null || !sealedWitness.clean() || timedOut || inFlight.get() > 0
            || readLeases.isEmpty() || candidates == null || candidates.isEmpty()) {
            return null;
        }
        var retention = registry.retainWriteWave(readLeases, candidates);
        if (retention != null) {
            handed = true;
        }
        return retention;
    }

    /** Closes the wave: seals the read phase if it is still open, then releases every read domain
     * that the handoff did not transfer. */
    public synchronized Witness close() {
        Witness sealed = sealReadPhase();
        if (sealed == null) {
            return null;
        }
        for (var lease : readLeases) {
            lease.close();
        }
        readLeases.clear();
        witness = sealed;
        Runnable hook = closeHook;
        closeHook = null;
        if (hook != null) {
            hook.run();
        }
        return witness;
    }

    /** The witness, or null while a timed-out wave still has tasks in flight. */
    public Witness witness() {
        return witness;
    }

    /** Runs once when the wave physically closes (the last read task has left and every lease that
     * was not handed off is released). A terminal step that needs the reads to have really exited
     * registers here instead of polling. A wave that already closed runs the hook immediately; an
     * unexecuted hook is never silently overwritten. */
    public synchronized void onClosed(Runnable hook) {
        Objects.requireNonNull(hook, "hook");
        if (witness != null) {
            hook.run();
            return;
        }
        if (closeHook != null && closeHook != hook) {
            throw new IllegalStateException("a read wave already registered its close hook");
        }
        closeHook = hook;
    }

    /** Whether the wave reached its terminal close; false while a task is still in flight. */
    public synchronized boolean closed() {
        return witness != null;
    }

    public NativeRowProgram<R> program(String rowKey) {
        return programs.get(rowKey);
    }

    private void execute(NativeRowProgram<R> program) {
        synchronized (this) {
            if (witness != null || closePending || timedOut) {
                program.refuse(NativeRowProgram.Refusal.NOT_RUN);
                program.clearAction();
                return;
            }
            inFlight.incrementAndGet();
        }
        try {
            executeStarted(program);
        } finally {
            if (inFlight.decrementAndGet() == 0 && closePending) {
                close();
            }
        }
    }

    private void executeStarted(NativeRowProgram<R> program) {
        if (timedOut) {
            program.refuse(NativeRowProgram.Refusal.NOT_RUN);
            program.clearAction();
            return;
        }
        ReadScope.Read read = scope.read(program.permit(), program.snapshot(), tick);
        if (!read.allowed()) {
            program.refuse(permitRefusal(read.verdict()));
            return;
        }
        NativeReadGuard.enter(program.rowKey());
        try {
            NativeRead<R> action = program.action();
            if (action == null) {
                program.refuse(NativeRowProgram.Refusal.NOT_RUN);
                return;
            }
            R value = action.read();
            if (timedOut) {
                program.refuse(NativeRowProgram.Refusal.NOT_RUN);
                return;
            }
            program.stage(value);
        } catch (Throwable failure) {
            NativeReadGuard.Refusal guard = NativeReadGuard.refusal();
            program.refuse(guard == null
                ? NativeRowProgram.Refusal.ACTION_FAILED : guardRefusal(guard));
            program.failure(failure);
        } finally {
            NativeReadGuard.Refusal guard = NativeReadGuard.refusal();
            NativeReadGuard.exit();
            if (guard != null) {
                program.refuse(guardRefusal(guard));
            }
        }
    }

    private static NativeRowProgram.Refusal permitRefusal(ReadScope.Verdict verdict) {
        return switch (verdict) {
            case ALLOWED -> throw new IllegalArgumentException("an allowed read has no refusal");
            case REFUSED_WAVE_CLOSED -> NativeRowProgram.Refusal.PERMIT_WAVE_CLOSED;
            case REFUSED_EXPIRED -> NativeRowProgram.Refusal.PERMIT_EXPIRED;
            case REFUSED_IDENTITY -> NativeRowProgram.Refusal.PERMIT_IDENTITY;
            case REFUSED_GENERATION -> NativeRowProgram.Refusal.PERMIT_GENERATION;
            case REFUSED_VERSION -> NativeRowProgram.Refusal.PERMIT_VERSION;
            case REFUSED_WRITER -> NativeRowProgram.Refusal.PERMIT_WRITER;
            case REFUSED_FOREIGN_WRITE -> NativeRowProgram.Refusal.PERMIT_FOREIGN_WRITE;
            case REFUSED_GROUP_NOT_DECLARED -> NativeRowProgram.Refusal.PERMIT_GROUP;
        };
    }

    private static NativeRowProgram.Refusal guardRefusal(NativeReadGuard.Refusal refusal) {
        return switch (refusal) {
            case WRITE -> NativeRowProgram.Refusal.GUARD_WRITE;
            case EVENT -> NativeRowProgram.Refusal.GUARD_EVENT;
            case HOST_CALLBACK -> NativeRowProgram.Refusal.GUARD_HOST_CALLBACK;
            case DRAW -> NativeRowProgram.Refusal.GUARD_DRAW;
            case CHUNK_DEMAND -> NativeRowProgram.Refusal.GUARD_CHUNK_DEMAND;
        };
    }
}
