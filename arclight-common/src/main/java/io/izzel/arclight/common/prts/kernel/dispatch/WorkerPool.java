/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.arena.ArenaSlot;
import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import io.izzel.arclight.common.prts.kernel.domain.entity.CancelToken;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityCandidateView;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityIntegrator;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.domain.entity.WorkBody;
import io.izzel.arclight.common.prts.kernel.domain.entity.WorkPlan.WorkBatch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BooleanSupplier;

/** The pool is never shared with the host or with a mod: it has a fixed size, its threads are
 * named so a result can be attributed to the thread that produced it, their priority never exceeds
 * the priority of the tick thread, and none of them is bound to a core. */
public final class WorkerPool {

    /** Kernel worker thread carrying fast-path thread-local slots so hot owner guards avoid
     * ThreadLocalMap hash probing on every entity/profiler/random/gossip check. */
    public static final class PrtsWorkerThread extends Thread
            implements io.izzel.arclight.common.prts.support.PrtsChunkDemand.WorkerChunkCache {
        public boolean ownerBodyActive;
        public int ownerBodyDepth;
        public boolean chunkDemandActive;
        public boolean playerRegionWorker;
        public Object ownerRandomContext;
        public Object workerFastRandom;
        public Object ownerUnitPermit;
        public Object ownerLeaseState;
        public Object ownerSideEffects;
        public Object tickParallelScope;
        public Object beParallelScope;
        public Object modWaveScope;
        public Object captureTickingBlockEntity;
        public Object captureTickingLevel;
        public Object captureTickingPos;
        public Object captureTickingEntity;
        public Object captureEntityChangeBlock;
        public boolean captureLastEntityChangeBlockResult;
        public Object arclightWorkerCaptures;
        public Object gossipFrame;
        public long[] waitSiteOpen;
        public Object lastChunkCache;
        public Object lastLevel;
        public long lastLevelChunkPos = Long.MIN_VALUE;
        public Object lastLevelChunk;
        public Object lastNeighborUpdaterLevel;
        public Object lastNeighborUpdater;
        public Object neighborUpdaters;
        public final long[] chunkCacheKeys = new long[16];
        public final Object[] chunkCacheVals = new Object[16];
        public int chunkCacheGen = 1;
        public final int[] chunkCacheSlotGen = new int[16];
        final WorkStealingDeque<Runnable> localDeque = new WorkStealingDeque<>(256);
        final WorkerPool ownerPool;
        final int poolIndex;
        volatile boolean parked;
        volatile boolean retired;
        // Owner-thread only. One returning callback can transfer exactly one permit.
        private boolean canHandOff;
        private Handoffs handoff;

        PrtsWorkerThread(ThreadGroup group, Runnable target, String name, WorkerPool ownerPool, int poolIndex) {
            super(group, target, name);
            this.ownerPool = ownerPool;
            this.poolIndex = poolIndex;
        }

        @Override
        public boolean chunkDemandActive() {
            return chunkDemandActive;
        }

        @Override
        public Object lookupChunkCache(Object cache, long chunkPos) {
            if (lastChunkCache == cache) {
                int slot = (((int) chunkPos) ^ (((int) (chunkPos >>> 32)) * 31)) & 15;
                if (chunkCacheSlotGen[slot] == chunkCacheGen && chunkCacheKeys[slot] == chunkPos) {
                    return chunkCacheVals[slot];
                }
            }
            return null;
        }

        @Override
        public void storeChunkCache(Object cache, long chunkPos, Object chunk) {
            if (lastChunkCache != cache) {
                lastChunkCache = cache;
                if (++chunkCacheGen == 0) {
                    java.util.Arrays.fill(chunkCacheSlotGen, 0);
                    chunkCacheGen = 1;
                }
            }
            int slot = (((int) chunkPos) ^ (((int) (chunkPos >>> 32)) * 31)) & 15;
            chunkCacheKeys[slot] = chunkPos;
            chunkCacheVals[slot] = chunk;
            chunkCacheSlotGen[slot] = chunkCacheGen;
        }

        /** Clears the wave-scoped 16-slot direct-mapped chunk cache in O(1) via generation bump. */
        public void clearChunkCache() {
            lastChunkCache = null;
            lastLevel = null;
            lastLevelChunkPos = Long.MIN_VALUE;
            lastLevelChunk = null;
            lastNeighborUpdaterLevel = null;
            lastNeighborUpdater = null;
            neighborUpdaters = null;
            if (++chunkCacheGen == 0) {
                java.util.Arrays.fill(chunkCacheSlotGen, 0);
                java.util.Arrays.fill(chunkCacheVals, null);
                chunkCacheGen = 1;
            }
        }
    }

    /** The shape of one pool. */
    public record Spec(int count, String namePrefix, int priority, int queueCap,
                       int batchChunks) {

        /** Validates the shape. */
        public Spec {
            if (count < 1) {
                throw new IllegalArgumentException("a pool needs at least one worker");
            }
            if (namePrefix == null || namePrefix.isEmpty()) {
                throw new IllegalArgumentException("a pool needs a thread name prefix");
            }
            if (queueCap < 1) {
                throw new IllegalArgumentException("a pool needs a positive queue capacity");
            }
            if (batchChunks < 1) {
                throw new IllegalArgumentException("a region needs at least one chunk");
            }
        }
    }

    /** The declarative registration of one worker thread class. A worker is the kernel's own
     * thread, so it is registered as a kernel holder rather than as an unregistered one. */
    public record ThreadClass(String threadClass, String threadName, HolderKind holderKind,
                              int worldScope, long exemptFlags) {
    }

    /** What a shutdown left behind: the queued work it refused before effect and the running work
     * that outlived the drain and wait budget. */
    public record ShutdownReport(boolean stopped, int cancelledInFlight, int remainingInFlight,
                                 boolean terminated, int queuedDropped, int runningPending) {

        /** The report shape before the drain counters existed. */
        public ShutdownReport(boolean stopped, int cancelledInFlight, int remainingInFlight,
                              boolean terminated) {
            this(stopped, cancelledInFlight, remainingInFlight, terminated, 0, remainingInFlight);
        }
    }

    /** The resource split at one instant: queued items, items a worker took, and the accepted sum
     * the queue capacity bounds. */
    record Stock(int queued, int running, int inFlight, int cap, int tokens, int alive) {
    }

    private record Item(WorkBatch batch, CancelToken token, WorkBody body, ArenaSlot slot,
                        ArenaSlot.Lease lease, WorkerHandle handle, Runnable task,
                        Runnable afterRelease, CompletableFuture<Void> future, Thread submitter) {
    }

    private final Spec spec;
    private final int retryBudget;
    private final DispatchReadings readings;
    private final ArenaLedger arena;
    private final Map<String, LinkedBlockingQueue<Item>> shards = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<Item> highPriorityQueue = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Item> genericQueue = new ConcurrentLinkedQueue<>();
    private final FastInbox fastInbox = new FastInbox();
    private final AtomicInteger legacyQueued = new AtomicInteger();
    private final AtomicInteger fastQueued = new AtomicInteger();
    private final AtomicInteger nonSlicedFastQueued = new AtomicInteger();
    private final AtomicLong parkedMask = new AtomicLong();
    private final AtomicInteger parkedCount = new AtomicInteger();
    private final AtomicInteger wakeCursor = new AtomicInteger();
    private volatile boolean tickActive;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger running = new AtomicInteger();
    private final ReentrantReadWriteLock drainLock = new ReentrantReadWriteLock();
    private final AtomicLong newestEpoch = new AtomicLong();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean shuttingDown = new AtomicBoolean();
    private final ConcurrentHashMap<GenericCancel, Integer> tokens = new ConcurrentHashMap<>();
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final List<ThreadClass> threadClasses = new CopyOnWriteArrayList<>();
    private volatile PrtsWorkerThread[] workerArray = new PrtsWorkerThread[0];

    private WorkerPool(Spec spec, int retryBudget, DispatchReadings readings, ArenaLedger arena) {
        this.spec = spec;
        this.retryBudget = retryBudget;
        this.readings = readings;
        this.arena = arena;
    }

    /** Opens a pool and starts its workers. */
    public static WorkerPool open(Spec spec, int retryBudget, DispatchReadings readings,
                                  ArenaLedger arena) {
        WorkerPool pool = new WorkerPool(spec, retryBudget, readings, arena);
        pool.start();
        return pool;
    }

    private static final ThreadGroup SERVER_THREAD_GROUP = resolveServerThreadGroup();

    private static ThreadGroup resolveServerThreadGroup() {
        try {
            Class<?> sided = Class.forName("net.neoforged.fml.util.thread.SidedThreadGroups");
            Object group = sided.getField("SERVER").get(null);
            return group instanceof ThreadGroup tg ? tg : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void start() {
        // The tick thread's priority is the ceiling: a worker must never preempt it.
        int priority = Math.min(Thread.NORM_PRIORITY, currentPriority());
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        PrtsWorkerThread[] started = new PrtsWorkerThread[spec.count()];
        for (int index = 0; index < spec.count(); index++) {
            PrtsWorkerThread thread = new PrtsWorkerThread(
                SERVER_THREAD_GROUP, this::work, spec.namePrefix() + index, this, index);
            if (contextClassLoader != null) {
                thread.setContextClassLoader(contextClassLoader);
            }
            thread.setDaemon(true);
            thread.setPriority(Math.max(Thread.MIN_PRIORITY, Math.min(priority, spec.priority())));
            started[index] = thread;
            threads.add(thread);
            threadClasses.add(new ThreadClass(threadClassOf(spec.namePrefix()), thread.getName(),
                HolderKind.KERNEL, 2, 0L));
            readings.noteThreadStarted();
        }
        this.workerArray = started;
        active.set(spec.count());
        try {
            for (PrtsWorkerThread thread : started) {
                thread.start();
            }
        } catch (Throwable failure) {
            // A partially started pool is never published to its caller.
            accepting.set(false);
            shuttingDown.set(true);
            wakeAllWorkers();
            throw failure;
        }
    }

    private static String threadClassOf(String namePrefix) {
        return namePrefix.endsWith("-") ? namePrefix.substring(0, namePrefix.length() - 1)
            : namePrefix;
    }

    private static int currentPriority() {
        try {
            return Thread.currentThread().getPriority();
        } catch (Throwable ignored) {
            return Thread.NORM_PRIORITY;
        }
    }

    /** Offers one batch to the pool. */
    public WorkerHandle submit(WorkBatch batch, CancelToken token, WorkBody body, ArenaSlot slot,
                               ArenaSlot.Lease lease) {
        if (!accepting.get() || active.get() <= 0) {
            return null;
        }
        if (inFlight.incrementAndGet() > spec.queueCap()) {
            inFlight.decrementAndGet();
            return null;
        }
        WorkerHandle handle = new WorkerHandle(batch.batchId(), batch.batchEpoch());
        Item item = new Item(batch, token, body, slot, lease, handle, null, null, null, Thread.currentThread());
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                return null;
            }
            retainToken(token);
            newestEpoch.accumulateAndGet(batch.batchEpoch(), Math::max);
            shards.computeIfAbsent(batch.task().worldId(), key -> new LinkedBlockingQueue<>()).offer(item);
            legacyQueued.incrementAndGet();
            readings.noteQueueDepth(queued());
            wakeParked(1);
        } finally {
            drainLock.readLock().unlock();
        }
        return handle;
    }

    /** The existing worker threads and shard queues as a generic executor. A task is enqueued on
     * one live shard, so no extra queue or thread is created; if no shard exists (the pool has not
     * dispatched a world yet) the caller gets a rejection and falls back to its own path. */
    public Executor executor() {
        return task -> {
            if (submitRunnable(task)) {
                return;
            }
            // A side task is not a dispatch batch: when no dispatch lane exists yet (the plan point
            // runs before the tick's first dispatch) the same workers take it from the domain-neutral
            // queue. A pool that refuses even that runs the task on the caller, so a plan point never
            // leaves a row without an answer.
            GenericCancel token = new GenericCancel() {
                @Override
                public boolean cancelled() {
                    return false;
                }

                @Override
                public boolean cancel() {
                    return false;
                }
            };
            GenericHandle handle = submitGeneric(ignored -> task.run(), token);
            if (handle == null) {
                task.run();
            }
        };
    }

    /** A domain-neutral job executed on the existing worker threads. */
    @FunctionalInterface
    public interface GenericJob {
        void run(GenericCancel token) throws Exception;
    }

    /** One half-open range slice {@code [from, to)} executed during dynamic parallel fanout. */
    @FunctionalInterface
    public interface RangeTask {
        void run(int from, int to);
    }

    /** One half-open range slice {@code [from, to)} with a caller/worker slot index {@code slot}. */
    @FunctionalInterface
    public interface IndexedRangeTask {
        void run(int slot, int from, int to);
    }

    /** Diagnostic property allowing the primary server thread to steal parallel slices (default false). */
    public static final String HOST_STEAL_PARALLEL_WORK_PROPERTY = "arclight.prts.hostStealParallelWork";
    private static volatile boolean HOST_STEAL_PARALLEL_WORK =
        Boolean.getBoolean(HOST_STEAL_PARALLEL_WORK_PROPERTY);

    /** Returns true only when diagnostic host-thread stealing of parallel worker slices is enabled. */
    public static boolean hostStealParallelWorkEnabled() {
        return HOST_STEAL_PARALLEL_WORK;
    }

    static void setHostStealParallelWorkForTests(boolean enabled) {
        HOST_STEAL_PARALLEL_WORK = enabled;
    }

    /** Executes {@code [0, count)} across pool workers using dynamic chunk stealing and a work-count
     * completion barrier. Non-worker callers (such as the primary server thread) offload all slices
     * to workers by default, falling back inline only if the pool rejects submission; nested worker
     * callers still participate directly to prevent pool starvation. */
    public void parallelFor(int count, int minChunk, RangeTask task) {
        if (count <= 0) {
            return;
        }
        runRanges(count, minChunk, count(), (slot, from, to) -> task.run(from, to));
    }

    /** Executes {@code [0, count)} with a distinct slot for each admitted participant. */
    public int parallelForIndexed(int count, int minChunk, int maxSlots, IndexedRangeTask task) {
        if (count <= 0) {
            return 0;
        }
        return runRanges(count, minChunk, Math.max(1, maxSlots), task);
    }

    /** Sizes per-participant scratch space for a scan with a minimum amount of work per slot. */
    public int scanSlots(int rows, int rowsPerSlot) {
        return Math.max(1, Math.min(alive(), Math.ceilDiv(rows, rowsPerSlot)));
    }

    private int runRanges(int count, int minChunk, int slots, IndexedRangeTask task) {
        int width = Math.min(slots, alive());
        // Preserve the original granularity on smaller pools. Wider pools need at least
        // two slices per participant for a second round of load balancing on large scans.
        int chunk = Math.max(minChunk, Math.ceilDiv(count, Math.max(48, 2 * width)));
        int chunks = Math.ceilDiv(count, chunk);
        boolean worker = Thread.currentThread() instanceof PrtsWorkerThread;
        boolean callerRuns = worker || HOST_STEAL_PARALLEL_WORK;
        int participants = Math.min(width, chunks);
        if (worker) {
            participants = Math.min(participants, Math.max(12, count() - 3) + 1);
        }
        int workers = participants - (callerRuns ? 1 : 0);
        if (workers <= 0 || !accepting()) {
            task.run(0, 0, count);
            return 1;
        }
        RangeExecution batch = new RangeExecution(count, chunk, chunks, task, callerRuns, null);
        int submitted = submitFastFanout(workers, batch);
        if (callerRuns || submitted == 0) {
            batch.drain(0, null);
        }
        batch.awaitAfter(null, false, null, 0L);
        return Math.max(1, submitted + (callerRuns ? 1 : 0));
    }

    /** Receives shutdown notification for each accepted copy removed before execution. */
    public interface DropAware extends Runnable {
        void dropped();
    }

    /**
     * Launches fixed-size ranges that can overlap other work.
     *
     * <p>The caller must join before reusing its inputs. Zero admissions run inline with the same boundaries.
     */
    public RangeExecution launchRanges(int count, int grain, int maxWorkers, RangeTask task) {
        if (count <= 0 || grain <= 0 || maxWorkers <= 0 || task == null) {
            throw new IllegalArgumentException("positive count, grain, worker limit and a task required");
        }
        int chunks = Math.ceilDiv(count, grain);
        RangeExecution batch = new RangeExecution(count, grain, chunks,
            (slot, from, to) -> task.run(from, to), false, this);
        // Queuing more drainers than live workers only consumes admission slots.
        int workers = Math.min(maxWorkers, alive());
        batch.submitted = submitFastFanout(Math.min(workers, chunks), batch);
        if (batch.submitted == 0) {
            batch.drain(0, null);
        }
        return batch;
    }

    /** Tracks slices so nested callers can finish with idle helpers still queued. */
    public static final class RangeExecution implements DropAware {
        private final int count;
        private final int chunk;
        private final int chunks;
        private final IndexedRangeTask task;
        private final AtomicInteger cursor = new AtomicInteger();
        private final AtomicInteger nextSlot;
        private final AtomicInteger remaining;
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        private final CompletableFuture<Void> done = new CompletableFuture<>();
        // Only launchRanges has slot-independent work that a waiting worker may steal.
        private final WorkerPool owner;
        private int submitted;

        private RangeExecution(int count, int chunk, int chunks, IndexedRangeTask task,
                               boolean callerRuns, WorkerPool owner) {
            this.owner = owner;
            this.count = count;
            this.chunk = chunk;
            this.chunks = chunks;
            this.task = task;
            nextSlot = new AtomicInteger(callerRuns ? 1 : 0);
            remaining = new AtomicInteger(chunks);
        }

        @Override
        public void run() {
            drain(nextSlot.getAndIncrement(), null);
        }

        public int submitted() {
            return submitted;
        }

        public boolean isDone() {
            return done.isDone();
        }

        /** Returns a dependent notification whose cancellation cannot release the writer barrier. */
        public CompletableFuture<Void> future() {
            return done.copy();
        }

        /** Runs at most one unclaimed range while the caller services a cooperative wait. */
        public boolean tryRunOne() {
            if (cursor.get() >= chunks) {
                return false;
            }
            int idx = cursor.getAndIncrement();
            if (idx < 0 || idx >= chunks) {
                return false;
            }
            try {
                runSlice(0, idx);
            } catch (Throwable cause) {
                abort(cause);
            } finally {
                finish(1);
            }
            return true;
        }

        /** Runs the overlap at most once, then drains writers even when that overlap fails. */
        public void awaitAfter(Runnable overlap, boolean deferLifecycle, BooleanSupplier stealer,
                               long stealYieldNanos) {
            long start = stealYieldNanos > 0L ? System.nanoTime() : 0L;
            if (overlap != null) {
                try {
                    overlap.run();
                } catch (Throwable cause) {
                    abort(cause);
                }
            }
            if (!done.isDone()) {
                long delay = stealYieldNanos > 0L ? Math.max(0L, stealYieldNanos - (System.nanoTime() - start)) : 0L;
                // A writer can join the range that just yielded its only worker.
                if (stealer == null && Thread.currentThread() instanceof PrtsWorkerThread worker
                        && worker.ownerPool == owner) {
                    stealer = this::tryRunOne;
                }
                CooperativeWait.awaitFuture(done, false, deferLifecycle, stealer, delay, 0L);
            }
            Throwable cause = failure.get();
            if (cause != null) {
                rethrowUnchecked(cause);
            }
        }

        private void runSlice(int slot, int index) {
            int from = index * chunk;
            task.run(slot, from, from + Math.min(count - from, chunk));
        }

        // A resumed indexed scan must reuse the same scratch slot, even on a different worker.
        private SlicedTask runTurn(WorkerPool pool) {
            int slot = nextSlot.getAndIncrement();
            if (!drain(slot, pool)) return null;
            return new SlicedTask() {
                @Override
                boolean runSlice() {
                    return drain(slot, pool);
                }

                @Override
                public void dropped() {
                    RangeExecution.this.dropped();
                }
            };
        }

        private boolean drain(int slot, WorkerPool pool) {
            int claimed = 0;
            try {
                int idx;
                while ((idx = cursor.getAndIncrement()) >= 0 && idx < chunks) {
                    claimed++;
                    runSlice(slot, idx);
                    if (pool != null && claimed % DRAIN_BURST == 0 && pool.hasQueuedPriorityWork()
                            && cursor.get() < chunks) {
                        return true;
                    }
                }
            } catch (Throwable t) {
                abort(t);
            } finally {
                finish(claimed);
            }
            return false;
        }

        private void abort(Throwable cause) {
            failure.compareAndSet(null, cause);
            // Close admission atomically. Already claimed slices still own their output.
            finish(chunks - cursor.getAndSet(chunks));
        }

        @Override
        public void dropped() {
            int unclaimed = chunks - cursor.getAndSet(chunks);
            if (unclaimed > 0) {
                failure.compareAndSet(null, new CancellationException("worker pool shut down"));
                finish(unclaimed);
            }
        }

        private void finish(int slices) {
            if (slices > 0 && remaining.addAndGet(-slices) == 0) {
                Throwable cause = failure.get();
                if (cause == null) {
                    done.complete(null);
                } else {
                    done.completeExceptionally(cause);
                }
            }
        }
    }

    /** Awaits {@code done} cooperatively while pumping host or owned-chunk-cache read demands. */
    public static void awaitFuture(CompletableFuture<?> done) {
        CooperativeWait.awaitFuture(done);
    }

    private static void rethrowUnchecked(Throwable t) {
        if (t instanceof RuntimeException re) {
            throw re;
        }
        if (t instanceof Error err) {
            throw err;
        }
        throw new RuntimeException(t);
    }

    private static final long AWAIT_SPIN_NANOS = 600_000L;

    /** Awaits every future in {@code futures} cooperatively while pumping host/worker demands. */
    public static void joinAll(List<CompletableFuture<Void>> futures) {
        CooperativeWait.joinAll(futures);
    }

    /** One submitted generic job: its completion future and cancellation token. */
    public record GenericHandle(CompletableFuture<Void> future, GenericCancel token) {
        public boolean cancel() { return token.cancel(); }
        public void await(long timeout, TimeUnit unit) throws Exception {
            if (!future.isDone()) {
                long spinUntil = System.nanoTime() + Math.min(AWAIT_SPIN_NANOS, unit.toNanos(timeout));
                while (!future.isDone() && System.nanoTime() < spinUntil) {
                    Thread.onSpinWait();
                }
            }
            if (future.isDone()) {
                future.get();
                return;
            }
            future.get(timeout, unit);
        }
    }

    /** Submits a critical-path generic job polled ahead of normal generic tasks. */
    public GenericHandle submitHighPriorityGeneric(GenericJob job, GenericCancel token) {
        if (job == null || token == null || !accepting.get() || active.get() <= 0) {
            return null;
        }
        if (inFlight.incrementAndGet() > spec.queueCap()) {
            inFlight.decrementAndGet();
            return null;
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        Item item = genericItem(job, token, null, future);
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                return null;
            }
            retainToken(token);
            highPriorityQueue.offer(item);
            legacyQueued.incrementAndGet();
            readings.noteQueueDepth(queued());
            wakeParked(1);
        } finally {
            drainLock.readLock().unlock();
        }
        return new GenericHandle(future, token);
    }

    /** Submits a generic job into the same pool/threads and the same backpressure budget. */
    public GenericHandle submitGeneric(GenericJob job, GenericCancel token) {
        return submitGeneric(job, token, null);
    }

    /** Submits one fast task to the owning worker's deque or the shared inbox. */
    public boolean submitFast(Runnable task) {
        return enqueueFast(1, task, true, null) != 0;
    }

    /**
     * Registers cleanup for accepted tasks discarded during shutdown.
     *
     * <p>A rejected submission still belongs to its caller and does not run either callback.
     */
    public boolean submitFast(Runnable task, Runnable onDrop) {
        if (task == null || onDrop == null) {
            return false;
        }
        return submitFast(new DropAware() {
            @Override public void run() {
                task.run();
            }

            @Override public void dropped() {
                onDrop.run();
            }
        });
    }

    /** Submits copies to the shared inbox without per-copy futures. */
    public int submitFastFanout(int copies, Runnable task) {
        return enqueueFast(copies, task, false, null);
    }

    private int enqueueFast(int copies, Runnable task, boolean local, GenericCancel token) {
        if (copies <= 0 || task == null || !accepting.get()) {
            return 0;
        }
        int admitted;
        // Keep publication inside the shutdown boundary, including the queue accounting.
        drainLock.readLock().lock();
        try {
            if (!accepting.get() || active.get() <= 0) {
                return 0;
            }
            admitted = reserveInFlightUpTo(copies, spec.queueCap());
            if (admitted == 0) {
                return 0;
            }
            if (token != null) {
                // Publish the full count before any copy can start and release its share.
                tokens.merge(token, admitted, Integer::sum);
            }
            if (local && Thread.currentThread() instanceof PrtsWorkerThread wt && wt.ownerPool == this) {
                wt.localDeque.pushBottom(task);
            } else {
                fastInbox.offer(task, admitted);
            }
            fastQueued.addAndGet(admitted);
            if (isPriorityFastTask(task)) {
                nonSlicedFastQueued.addAndGet(admitted);
            }
        } finally {
            drainLock.readLock().unlock();
        }
        wakeParked(admitted);
        return admitted;
    }

    /** Submits {@code copies} identical generic jobs through the shared inbox. */
    public int submitGenericFanout(int copies, GenericJob job, GenericCancel token) {
        if (copies <= 0 || job == null || token == null || !accepting.get() || active.get() <= 0) {
            return 0;
        }
        DropAware shared = new DropAware() {
            @Override
            public void run() {
                try {
                    if (!token.cancelled()) {
                        job.run(token);
                    }
                } catch (Exception ignored) {
                    // These jobs have no result channel. Their failures must stay local to the copy.
                } finally {
                    releaseToken(token);
                }
            }

            @Override
            public void dropped() {
                releaseToken(token);
            }
        };
        return enqueueFast(copies, shared, false, token);
    }

    /** Admits a batch of distinct generic jobs under one shared lock and wakes the workers once. */
    public int submitGenericBatch(GenericJob[] jobs, GenericCancel token) {
        if (jobs == null || jobs.length == 0 || token == null || !accepting.get() || active.get() <= 0) {
            return 0;
        }
        if (jobs.length == 1) {
            return jobs[0] != null && submitGeneric(jobs[0], token, null) != null ? 1 : 0;
        }
        int admitted = reserveInFlightUpTo(jobs.length, spec.queueCap());
        if (admitted <= 0) {
            return 0;
        }
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.addAndGet(-admitted);
                return 0;
            }
            int offered = 0;
            for (int i = 0; i < admitted; i++) {
                GenericJob job = jobs[i];
                if (job != null) {
                    retainToken(token);
                    genericQueue.offer(genericItem(job, token, null, new CompletableFuture<>()));
                    offered++;
                }
            }
            if (offered < admitted) {
                inFlight.addAndGet(offered - admitted);
            }
            if (offered > 0) {
                legacyQueued.addAndGet(offered);
                readings.noteQueueDepth(queued());
                wakeParked(offered);
            }
            return offered;
        } finally {
            drainLock.readLock().unlock();
        }
    }

    private int reserveInFlightUpTo(int wanted, int cap) {
        while (true) {
            int cur = inFlight.get();
            int avail = cap - cur;
            if (avail <= 0) {
                return 0;
            }
            int take = Math.min(wanted, avail);
            if (inFlight.compareAndSet(cur, cur + take)) {
                return take;
            }
        }
    }

    /** Submits one generic job and runs a completion hook after its in-flight slot is released. */
    public GenericHandle submitGeneric(GenericJob job, GenericCancel token, Runnable afterRelease) {
        if (job == null || token == null || !accepting.get() || active.get() <= 0) {
            return null;
        }
        if (inFlight.incrementAndGet() > spec.queueCap()) {
            inFlight.decrementAndGet();
            return null;
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        Item item = genericItem(job, token, afterRelease, future);
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                return null;
            }
            retainToken(token);
            genericQueue.offer(item);
            legacyQueued.incrementAndGet();
            readings.noteQueueDepth(queued());
            wakeParked(1);
        } finally {
            drainLock.readLock().unlock();
        }
        return new GenericHandle(future, token);
    }

    /** One of two independent original actions whose queue capacity is reserved together. */
    public record PairAction(GenericJob job, GenericCancel token, Runnable afterRelease) {
        public PairAction {
            java.util.Objects.requireNonNull(job);
            java.util.Objects.requireNonNull(token);
            java.util.Objects.requireNonNull(afterRelease);
        }
    }

    /** Makes both actions visible together. A refusal leaves both actions with the caller. */
    public boolean submitPair(PairAction first, PairAction second) {
        if (first.token().equals(second.token()) || first.token().cancelled() || second.token().cancelled()
            || !accepting.get() || active.get() < 2 || spec.queueCap() < 2) {
            return false;
        }
        drainLock.writeLock().lock();
        try {
            if (!accepting.get() || active.get() < 2 || spec.queueCap() < 2) return false;
            var left = genericItem(first.job(), first.token(), first.afterRelease(), new CompletableFuture<>());
            var right = genericItem(second.job(), second.token(), second.afterRelease(), new CompletableFuture<>());
            if (inFlight.addAndGet(2) > spec.queueCap()) {
                inFlight.addAndGet(-2);
                return false;
            }
            retainToken(first.token());
            retainToken(second.token());
            genericQueue.add(left);
            genericQueue.add(right);
            legacyQueued.addAndGet(2);
            readings.noteQueueDepth(queued());
            wakeParked(2);
            return true;
        } finally {
            drainLock.writeLock().unlock();
        }
    }

    private void retainToken(GenericCancel token) {
        tokens.merge(token, 1, Integer::sum);
    }

    private void releaseToken(GenericCancel token) {
        tokens.computeIfPresent(token, (key, count) -> count == 1 ? null : count - 1);
    }

    private Item genericItem(GenericJob job, GenericCancel token, Runnable afterRelease,
                             CompletableFuture<Void> future) {
        return new Item(null, null, null, null, null, null, () -> {
            try {
                if (token.cancelled()) throw new WorkBody.CancelledFault();
                job.run(token);
                future.complete(null);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        }, () -> {
            releaseToken(token);
            if (afterRelease != null) afterRelease.run();
        }, future, null);
    }

    private boolean submitRunnable(Runnable task) {
        if (task == null || !accepting.get() || active.get() <= 0) {
            return false;
        }
        if (inFlight.incrementAndGet() > spec.queueCap()) {
            inFlight.decrementAndGet();
            return false;
        }
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                return false;
            }
            LinkedBlockingQueue<Item> shard = null;
            for (LinkedBlockingQueue<Item> candidate : shards.values()) {
                shard = candidate;
                break;
            }
            if (shard == null) {
                inFlight.decrementAndGet();
                return false;
            }
            shard.offer(new Item(null, null, null, null, null, null, task, null, null, null));
            legacyQueued.incrementAndGet();
            readings.noteQueueDepth(queued());
            wakeParked(1);
        } finally {
            drainLock.readLock().unlock();
        }
        return true;
    }

    /** Runs one admitted frozen batch of the calling thread, if an eligible shard head is ready. */
    public boolean serviceFrozenBatch() {
        if (FaultInjection.enabled() || !drainLock.writeLock().tryLock()) return false;
        Item item;
        try {
            item = claimFrozenBatch(Thread.currentThread());
        } finally {
            drainLock.writeLock().unlock();
        }
        if (item == null) return false;
        runItem(item, false);
        return true;
    }

    private Item claimFrozenBatch(Thread caller) {
        if (!accepting.get() || active.get() <= 0) return null;
        int remaining = spec.queueCap();
        for (LinkedBlockingQueue<Item> shard : shards.values()) {
            if (eligibleFrozenBatch(shard.peek(), caller)) {
                Item polled = shard.poll();
                if (polled == null) {
                    return null;
                }
                legacyQueued.decrementAndGet();
                running.incrementAndGet();
                return polled;
            }
            if (--remaining == 0) break;
        }
        return null;
    }

    private boolean eligibleFrozenBatch(Item item, Thread caller) {
        if (item == null || item.body() != EntityIntegrator.INSTANCE || item.submitter() != caller
            || item.handle().isDone() || item.token().cancelled()) return false;
        WorkBatch batch = item.batch();
        ArenaSlot slot = item.slot();
        ArenaSlot.Lease lease = item.lease();
        return batch.batchEpoch() == newestEpoch.get() && batch.batchEpoch() == item.token().batchEpoch()
            && batch.task().worldId().equals(batch.view().worldId()) && batch.task().worldEpoch() == batch.view().worldEpoch()
            && batch.rangeEnd() <= batch.view().count() && batch.task().entityCount() <= EntityCandidateView.MAX_CANDIDATES
            && lease != null && slot != null && slot.state() == ArenaSlot.State.PINNED
            && lease.ownerBatchId() == batch.batchId() && lease.ownerPlanEpoch() == batch.batchEpoch()
            && lease.slotIndex() == slot.index() && lease.generation() == slot.generation()
            && lease.scratch() == slot.scratch() && slot.ownerBatchId() == batch.batchId()
            && lease.segment().segmentKind() == EntityIntegrator.SEGMENT_KIND
            && lease.segment().worldId().equals(batch.task().worldId())
            && lease.segment().regionId().equals(batch.task().regionId())
            && lease.segment().equals(slot.segment());
    }

    public static final String WORKER_SPIN_MICROS_PROPERTY = "arclight.prts.workerSpinMicros";
    private static final long DEFAULT_ACTIVE_SPIN_NANOS = 80_000L;
    private static final long WIDE_POOL_SPIN_NANOS = 40_000L;
    private static final long TIGHT_HEADROOM_SPIN_NANOS = 25_000L;
    private static final long OVERSUBSCRIBED_SPIN_NANOS = 15_000L;

    /** Marks whether the host server is currently executing inside an active tick. */
    public void setTickActive(boolean active) {
        this.tickActive = active;
    }

    /** Returns whether the pool is currently in its active intra-tick spin phase. */
    public boolean isTickActive() {
        return this.tickActive;
    }

    /** Computes active-tick worker spin budget in nanoseconds. */
    public static long spinBudgetNanos(int workerCount, int availableProcessors) {
        return spinBudgetNanos(workerCount, availableProcessors, true);
    }

    /** Computes worker spin budget in nanoseconds, yielding immediately between ticks when
     * {@code tickActive} is false and staying warm across intra-tick wave gaps when active. */
    public static long spinBudgetNanos(int workerCount, int availableProcessors, boolean tickActive) {
        if (!tickActive) {
            return 0L;
        }
        String raw = System.getProperty(WORKER_SPIN_MICROS_PROPERTY);
        if (raw != null && !raw.isBlank()) {
            try {
                long micros = Long.parseLong(raw.trim());
                return micros <= 0L ? 0L : Math.min(2_000_000L, micros * 1_000L);
            } catch (NumberFormatException ignored) {
            }
        }
        int oversubThreshold = Math.max(2, availableProcessors - 1);
        if (workerCount >= oversubThreshold) {
            return OVERSUBSCRIBED_SPIN_NANOS;
        }
        int tightThreshold = Math.max(2, availableProcessors - 2);
        if (workerCount >= tightThreshold) {
            return TIGHT_HEADROOM_SPIN_NANOS;
        }
        return workerCount >= 12 ? WIDE_POOL_SPIN_NANOS : DEFAULT_ACTIVE_SPIN_NANOS;
    }

    private void wakeParked(int maxToWake) {
        if (maxToWake <= 0) {
            return;
        }
        // Cap synchronous host-thread unpark fanout to 2; woken workers cascade remaining wakes
        // in O(log W) before executing tasks, avoiding host-thread futex contention storms.
        int limit = (maxToWake > 2 && !(Thread.currentThread() instanceof PrtsWorkerThread))
            ? 2 : maxToWake;
        PrtsWorkerThread[] workers = this.workerArray;
        int n = workers.length;
        if (n == 0) {
            return;
        }
        if (n <= 64) {
            long mask = parkedMask.get();
            if (mask == 0L) {
                return;
            }
            int rot = java.util.concurrent.ThreadLocalRandom.current().nextInt(64);
            while (mask != 0L) {
                long rotated = Long.rotateRight(mask, rot);
                long claim = 0L;
                int picked = 0;
                long rem = rotated;
                while (rem != 0L && picked < limit) {
                    int tz = Long.numberOfTrailingZeros(rem);
                    rem &= rem - 1L;
                    int idx = (tz + rot) & 63;
                    if (idx < n) {
                        claim |= (1L << idx);
                        picked++;
                    }
                }
                if (claim == 0L) {
                    return;
                }
                if (parkedMask.compareAndSet(mask, mask & ~claim)) {
                    long bits = claim;
                    while (bits != 0L) {
                        int idx = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        PrtsWorkerThread w = workers[idx];
                        if (w != null) {
                            LockSupport.unpark(w);
                        }
                    }
                    return;
                }
                mask = parkedMask.get();
            }
            return;
        }
        if (parkedCount.get() <= 0) {
            return;
        }
        int start = (wakeCursor.getAndIncrement() & 0x7FFFFFFF) % n;
        int woken = 0;
        for (int i = 0; i < n && woken < limit; i++) {
            PrtsWorkerThread w = workers[(start + i) % n];
            if (w.parked && !w.retired) {
                w.parked = false;
                LockSupport.unpark(w);
                woken++;
            }
        }
    }

    private void cascadeWakeIfNeeded() {
        int rem = fastQueued.get() + legacyQueued.get();
        if (rem > 0 && (parkedMask.get() != 0L || parkedCount.get() > 0)) {
            wakeParked(Math.min(rem, 2));
        }
    }

    private void wakeAllWorkers() {
        parkedMask.set(0L);
        PrtsWorkerThread[] workers = this.workerArray;
        for (int i = 0; i < workers.length; i++) {
            PrtsWorkerThread w = workers[i];
            w.parked = false;
            LockSupport.unpark(w);
        }
    }

    private void setParkedBit(long bit) {
        long cur;
        do {
            cur = parkedMask.get();
        } while (!parkedMask.compareAndSet(cur, cur | bit));
    }

    private void clearParkedBit(long bit) {
        long cur;
        do {
            cur = parkedMask.get();
            if ((cur & bit) == 0L) {
                return;
            }
        } while (!parkedMask.compareAndSet(cur, cur & ~bit));
    }

    private void handoffWakeOnExit() {
        if (!shuttingDown.get() && (fastQueued.get() > 0 || legacyQueued.get() > 0)) {
            wakeParked(1);
        }
    }

    private Runnable pollFastTask(PrtsWorkerThread self, boolean preferInbox) {
        if (fastQueued.get() <= 0) {
            return null;
        }
        Runnable task = preferInbox ? fastInbox.poll() : null;
        // Only the owner pushes. If the deque is empty, skip the volatile bottom write
        // and fence in popBottom. A racing thief can only make an existing task disappear.
        if (task == null && self != null && !self.localDeque.isEmpty()) {
            task = self.localDeque.popBottom();
        }
        if (task == null && !preferInbox) task = fastInbox.poll();
        if (task == null) {
            PrtsWorkerThread[] workers = this.workerArray;
            int n = workers.length;
            if (n > 1) {
                int start = self != null ? self.poolIndex : 0;
                for (int offset = 1; offset < n; offset++) {
                    PrtsWorkerThread victim = workers[(start + offset) % n];
                    if (victim != self) {
                        task = victim.localDeque.stealTop();
                        if (task != null) {
                            break;
                        }
                    }
                }
            }
        }
        if (task != null) {
            fastQueued.decrementAndGet();
            if (isPriorityFastTask(task)) {
                nonSlicedFastQueued.decrementAndGet();
            }
            running.incrementAndGet();
        }
        return task;
    }

    private static boolean isPriorityFastTask(Runnable task) {
        return !(task instanceof SlicedTask) && !(task instanceof RangeExecution);
    }

    // A true result transfers this copy's reservation to another turn in the pool.
    abstract static class SlicedTask implements DropAware {
        abstract boolean runSlice();

        @Override
        public final void run() {
            while (runSlice()) {
                // Direct invocation has no pool loop to own a continuation.
            }
        }
    }

    boolean hasQueuedLegacyWork() {
        return legacyQueued.get() > 0;
    }

    /** True when legacy work or non-sliced fast fanout work (such as vanilla BE waves) is queued. */
    boolean hasQueuedPriorityWork() {
        return legacyQueued.get() > 0 || nonSlicedFastQueued.get() > 0;
    }

    // A yielded task keeps its original in-flight permit, even at capacity.
    // Use the normal publication lock so shutdown either sees the copy or refuses it.
    private boolean requeueSlice(SlicedTask task) {
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) return false;
            fastInbox.offer(task, 1);
            fastQueued.incrementAndGet();
            return true;
        } finally {
            drainLock.readLock().unlock();
        }
    }

    // Several previously accepted lane waiters can run inline on one callback at
    // capacity. Give their drainers one turn each on the returning callback's slot.
    private static final class Handoffs extends SlicedTask {
        final ArrayDeque<SlicedTask> pending = new ArrayDeque<>(2);

        @Override
        boolean runSlice() {
            SlicedTask task = pending.removeFirst();
            if (task.runSlice()) pending.addLast(task);
            return !pending.isEmpty();
        }

        @Override
        public void dropped() {
            for (SlicedTask task : pending) notifyDropped(task);
        }
    }

    // The callback must return and release its keys before this permit is reused.
    boolean handOffOnReturn(SlicedTask successor, AtomicInteger activeWorkers) {
        if (!(Thread.currentThread() instanceof PrtsWorkerThread worker) || worker.ownerPool != this
                || !worker.canHandOff || !accepting.get() || !activeWorkers.compareAndSet(0, 1)) {
            return false;
        }
        if (worker.handoff == null) worker.handoff = new Handoffs();
        worker.handoff.pending.addLast(successor);
        return true;
    }

    private boolean runFastTask(Runnable task, PrtsWorkerThread worker) {
        SlicedTask next = null;
        if (worker != null) {
            worker.canHandOff = true;
            if (task instanceof Handoffs batch) worker.handoff = batch;
        }
        try {
            if (task instanceof SlicedTask sliced) {
                if (sliced.runSlice()) next = sliced;
            } else if (task instanceof RangeExecution ranges) {
                next = ranges.runTurn(this);
            } else {
                task.run();
            }
        } catch (Throwable ignored) {
            // A callback may have registered successors before throwing.
        } finally {
            if (worker != null) {
                worker.canHandOff = false;
                Handoffs batch = worker.handoff;
                worker.handoff = null;
                if (batch != null) {
                    if (next != null && next != batch) batch.pending.addLast(next);
                    next = batch.pending.isEmpty() ? null : batch;
                }
            }
            if (next != null && requeueSlice(next)) {
                wakeParked(1);
            } else {
                if (next != null) notifyDropped(next);
                inFlight.decrementAndGet();
            }
            running.decrementAndGet();
        }
        return next != null;
    }

    // Bound fast-queue preference without taking the shared legacy lock on every fast task.
    static final int FAST_BURST = 32;

    // A range or graph node can cover many rows. Check for queued writers
    // more often inside drains without changing the local/inbox polling ratio.
    static final int DRAIN_BURST = 8;

    private void work() {
        Thread self = Thread.currentThread();
        PrtsWorkerThread prtsSelf = self instanceof PrtsWorkerThread wt ? wt : null;
        int availCores = Runtime.getRuntime().availableProcessors();
        boolean recentlyActive = false;
        int fastBudget = FAST_BURST;
        int fastTurns = 0;
        while (!shuttingDown.get() && (prtsSelf == null || !prtsSelf.retired)) {
            // Interrupts belong to the preceding job. Shutdown and retirement have explicit flags.
            Thread.interrupted();
            Item item = null;
            if (fastBudget == 0) {
                fastBudget = FAST_BURST;
                if (legacyQueued.get() > 0) item = poll();
            }
            // A sliced task resets the legacy budget every turn. Keep local/inbox
            // fairness independent so a stream of slices cannot starve local work.
            Runnable fast = item == null ? pollFastTask(prtsSelf, fastTurns % FAST_BURST == 0) : null;
            if (fast != null) {
                fastTurns++;
                cascadeWakeIfNeeded();
                fastBudget = runFastTask(fast, prtsSelf) ? 0 : fastBudget - 1;
                recentlyActive = true;
                if (prtsSelf != null ? prtsSelf.retired : !threads.contains(self)) {
                    handoffWakeOnExit();
                    return;
                }
                continue;
            }
            if (item == null && legacyQueued.get() > 0) item = poll();
            fastBudget = FAST_BURST;
            if (item != null) {
                cascadeWakeIfNeeded();
                runItem(item, true);
                recentlyActive = true;
                if (prtsSelf != null ? prtsSelf.retired : !threads.contains(self)) {
                    handoffWakeOnExit();
                    return;
                }
                continue;
            }
            if (recentlyActive) {
                long spinBudget = spinBudgetNanos(spec.count(), availCores, this.tickActive);
                if (this.tickActive && spinBudget > 0L && prtsSelf != null) {
                    if (prtsSelf.poolIndex < 2) {
                        spinBudget = Math.max(spinBudget, DEFAULT_ACTIVE_SPIN_NANOS);
                    } else if (spec.count() >= 8 && prtsSelf.poolIndex >= 4) {
                        spinBudget >>>= 1;
                    }
                }
                if (spinBudget > 0L) {
                    long spinDeadline = System.nanoTime() + spinBudget;
                    int iter = 0;
                    boolean found = false;
                    while (!shuttingDown.get()) {
                        if (fastQueued.get() > 0 || legacyQueued.get() > 0) {
                            found = true;
                            break;
                        }
                        Thread.onSpinWait();
                        if ((++iter & 31) == 0 && System.nanoTime() >= spinDeadline) {
                            break;
                        }
                    }
                    if (found) {
                        continue;
                    }
                }
                recentlyActive = false;
            }
            if (shuttingDown.get()) {
                return;
            }
            if (prtsSelf != null ? prtsSelf.retired : !threads.contains(self)) {
                handoffWakeOnExit();
                return;
            }
            if (prtsSelf != null && prtsSelf.poolIndex < 64 && this.workerArray.length <= 64) {
                long bit = 1L << prtsSelf.poolIndex;
                setParkedBit(bit);
                try {
                    if (fastQueued.get() > 0 || legacyQueued.get() > 0
                        || shuttingDown.get() || prtsSelf.retired) {
                        continue;
                    }
                    LockSupport.parkNanos(50_000_000L);
                } finally {
                    clearParkedBit(bit);
                }
            } else if (prtsSelf != null) {
                prtsSelf.parked = true;
                parkedCount.incrementAndGet();
                try {
                    if (fastQueued.get() > 0 || legacyQueued.get() > 0
                        || shuttingDown.get() || prtsSelf.retired) {
                        continue;
                    }
                    LockSupport.parkNanos(50_000_000L);
                } finally {
                    prtsSelf.parked = false;
                    parkedCount.decrementAndGet();
                }
            } else {
                LockSupport.parkNanos(50_000_000L);
            }
            if (prtsSelf != null ? prtsSelf.retired : !threads.contains(self)) {
                handoffWakeOnExit();
                return;
            }
        }
    }

    private Item poll() {
        drainLock.readLock().lock();
        try {
            Item urgent = highPriorityQueue.poll();
            if (urgent != null) {
                legacyQueued.decrementAndGet();
                running.incrementAndGet();
                return urgent;
            }
            Item generic = genericQueue.poll();
            if (generic != null) {
                legacyQueued.decrementAndGet();
                running.incrementAndGet();
                return generic;
            }
            for (LinkedBlockingQueue<Item> shard : shards.values()) {
                Item item = shard.poll();
                if (item != null) {
                    legacyQueued.decrementAndGet();
                    running.incrementAndGet();
                    return item;
                }
            }
            return null;
        } finally {
            drainLock.readLock().unlock();
        }
    }

    // A returning generic worker still counts as running. If the release
    // hook filled the queue, help one slice here before retrying admission.
    // Children registered during that slice join the same round-robin batch.
    private void resumeChildren(Handoffs batch) {
        while (submitFastFanout(1, batch) == 0) {
            if (!accepting.get()) {
                notifyDropped(batch);
                return;
            }
            if (!batch.runSlice()) return;
        }
    }

    private void runItem(Item item, boolean worker) {
        try {
            runItemBody(item, worker);
        } finally {
            running.decrementAndGet();
        }
    }

    private void runItemBody(Item item, boolean worker) {
        Thread self = Thread.currentThread();
        if (item.task() != null) {
            PrtsWorkerThread current = worker && self instanceof PrtsWorkerThread wt ? wt : null;
            if (current != null) current.canHandOff = true;
            try {
                item.task().run();
            } catch (Throwable ignored) {
                // The ownership lease marks a task that never answered as pending, so the host
                // entry runs the row; a failed executor task must not kill the worker.
            } finally {
                // Completion hooks may use the released slot for a dependent job.
                // Keep children visible to cooperative waits during the hook.
                inFlight.decrementAndGet();
                try {
                    readings.noteQueueDepth(queued());
                    notifyReleased(item);
                } finally {
                    if (current != null) {
                        try {
                            if (current.handoff != null) resumeChildren(current.handoff);
                        } finally {
                            current.canHandOff = false;
                            current.handoff = null;
                        }
                    }
                }
            }
            return;
        }
        // A declared fault sleeps here, before the execution clock, so a fault leg never lands in
        // the worker cost row.
        if (worker) FaultInjection.pauseWorker();
        long startedAt = System.nanoTime();
        TaskOutcome outcome;
        int attempts = 0;
        try {
            while (true) {
                try {
                    if (item.token().cancelled()) {
                        throw new WorkBody.CancelledFault();
                    }
                    long checksum = item.body().run(item.batch(), item.lease().scratch(),
                        item.token());
                    boolean published = item.slot().publish(item.lease());
                    if (!published) {
                        outcome = TaskOutcome.fellback(item.batch().batchId(), attempts, self,
                            RejectCode.WRITE_DENIED_NOT_OWNER.text());
                        break;
                    }
                    outcome = TaskOutcome.executed(item.batch().batchId(), attempts, self,
                        item.slot().ref(), checksum);
                    break;
                } catch (WorkBody.RetryableFault e) {
                    attempts++;
                    if (attempts <= retryBudget && !item.token().cancelled()) {
                        continue;
                    }
                    outcome = TaskOutcome.retried(item.batch().batchId(), attempts, self,
                        RejectCode.VERSION_MISMATCH.text());
                    break;
                } catch (WorkBody.CancelledFault e) {
                    outcome = TaskOutcome.cancelled(item.batch().batchId(), attempts,
                        self.threadId(), self.getName(), RejectCode.TICK_BUDGET_EXHAUSTED.text());
                    break;
                } catch (WorkBody.NonRetryableFault e) {
                    outcome = TaskOutcome.fellback(item.batch().batchId(), attempts, self,
                        RejectCode.WRITE_DENIED_NOT_OWNER.text());
                    break;
                } catch (Throwable t) {
                    outcome = TaskOutcome.failed(item.batch().batchId(), attempts, self,
                        RejectCode.PROGRESS_UNOBSERVED.text());
                    if (worker) retire(self);
                    break;
                }
            }
        } finally {
            readings.noteExecution(self.getName(), System.nanoTime() - startedAt);
            inFlight.decrementAndGet();
            releaseToken(item.token());
            readings.noteQueueDepth(queued());
        }
        // The epoch makes a result late whether or not the merge completed the handle first; the
        // release goes through the lease, so a reused slot refuses it instead of being freed.
        boolean currentEpoch = item.batch().batchEpoch() >= newestEpoch.get();
        boolean accepted = currentEpoch && item.handle().complete(outcome);
        if (!currentEpoch) {
            readings.noteLateEpochResult();
        } else if (!accepted) {
            readings.noteLateResult();
        }
        if (!accepted || outcome.status() != TaskOutcome.Status.EXECUTED) {
            // The body has returned, so the buffer may be reused; a release the merge made first is
            // answered ALREADY_RELEASED and changes nothing.
            arena.release(item.lease(), true);
        }
    }

    private void retire(Thread thread) {
        if (thread instanceof PrtsWorkerThread wt) {
            wt.retired = true;
            wt.parked = false;
            if (wt.poolIndex < 64) {
                clearParkedBit(1L << wt.poolIndex);
            }
            LockSupport.unpark(wt);
        }
        if (threads.remove(thread)) {
            int left = active.decrementAndGet();
            readings.noteThreadRetired();
            if (left == 0) {
                // No successor can drain items already accepted for this generation.
                stopAdmission();
                drainQueued();
            }
        }
    }

    private void stopAdmission() {
        drainLock.writeLock().lock();
        try {
            accepting.set(false);
            shuttingDown.set(true);
        } finally {
            drainLock.writeLock().unlock();
        }
    }

    /** Stops the pool in the ordered steps shutdown uses everywhere: it refuses new work, cancels
     * every live token, drops what is still queued before effect, then waits a bounded time for the
     * bodies that already started. The stopDispatch flag is retained for source compatibility; a
     * shutdown always refuses new work. */
    public ShutdownReport shutdown(boolean stopDispatch, boolean awaitInFlight,
                                   long awaitTerminationMs) {
        stopAdmission();
        wakeAllWorkers();
        int cancelled = 0;
        for (GenericCancel token : tokens.keySet()) {
            try {
                if (token.cancel()) {
                    cancelled++;
                }
            } catch (Throwable failure) {
                // A faulty cancellation hook must not prevent other tokens or queues from draining.
                System.getLogger(WorkerPool.class.getName()).log(System.Logger.Level.WARNING,
                    "Worker cancellation callback failed", failure);
            }
        }
        int queuedDropped = drainQueued();
        long budget = TimeUnit.MILLISECONDS.toNanos(Math.max(0L, awaitTerminationMs));
        long start = System.nanoTime();
        Thread self = Thread.currentThread();
        boolean selfWorker = self instanceof PrtsWorkerThread wt && wt.ownerPool == this;
        // Retirement removes workers from dispatch before their final context cleanup returns.
        // Use the original roster and share a single wait budget across all of its threads.
        for (Thread thread : workerArray) {
            if (thread == self || !thread.isAlive()) {
                continue;
            }
            long left = budget - (System.nanoTime() - start);
            if (left <= 0L) {
                break;
            }
            try {
                TimeUnit.NANOSECONDS.timedJoin(thread, left);
            } catch (InterruptedException e) {
                self.interrupt();
                break;
            }
        }
        // A host may still be servicing a frozen batch outside the worker roster.
        while (awaitInFlight && !selfWorker && running.get() > 0 && !self.isInterrupted()) {
            long left = budget - (System.nanoTime() - start);
            if (left <= 0L) {
                break;
            }
            LockSupport.parkNanos(Math.min(2_000_000L, left));
        }
        boolean terminated = true;
        for (Thread thread : workerArray) {
            if (thread.isAlive()) {
                terminated = false;
                break;
            }
        }
        return new ShutdownReport(stopDispatch, cancelled, inFlight.get(), terminated,
            queuedDropped, running.get());
    }

    private static void notifyReleased(Item item) {
        if (item.afterRelease() != null) {
            try {
                item.afterRelease().run();
            } catch (Throwable ignored) {
                // A failed notification cannot strand other accepted work during shutdown.
            }
        }
    }

    private static void notifyDropped(Runnable task) {
        if (task instanceof DropAware aware) {
            try {
                aware.dropped();
            } catch (Throwable ignored) {
                // A faulty callback must not strand unrelated accepted work.
            }
        }
    }

    private int drainQueued() {
        List<Item> drained = new ArrayList<>();
        drainLock.writeLock().lock();
        try {
            for (Item queued; (queued = highPriorityQueue.poll()) != null; ) {
                drained.add(queued);
            }
            for (Item queued; (queued = genericQueue.poll()) != null; ) {
                drained.add(queued);
            }
            for (LinkedBlockingQueue<Item> shard : shards.values()) {
                shard.drainTo(drained);
            }
        } finally {
            drainLock.writeLock().unlock();
        }
        int fastDropped = 0;
        int[] priorityDropped = new int[1];
        for (Runnable task; (task = fastInbox.poll()) != null; ) {
            if (isPriorityFastTask(task)) {
                priorityDropped[0]++;
            }
            notifyDropped(task);
            fastDropped++;
        }
        PrtsWorkerThread[] workers = this.workerArray;
        for (int i = 0; i < workers.length; i++) {
            fastDropped += workers[i].localDeque.drainTo(task -> {
                if (isPriorityFastTask(task)) {
                    priorityDropped[0]++;
                }
                notifyDropped(task);
            });
        }
        if (priorityDropped[0] > 0) {
            nonSlicedFastQueued.addAndGet(-priorityDropped[0]);
        }
        if (fastDropped > 0) {
            fastQueued.addAndGet(-fastDropped);
            inFlight.addAndGet(-fastDropped);
        }
        for (Item item : drained) {
            legacyQueued.decrementAndGet();
            inFlight.decrementAndGet();
            if (item.token() != null) {
                item.token().cancel();
                releaseToken(item.token());
            }
            if (item.future() != null) {
                item.future().completeExceptionally(
                    new CancellationException("worker pool shut down"));
                notifyReleased(item);
            } else if (item.handle() != null) {
                item.handle().complete(TaskOutcome.cancelled(item.batch().batchId(), 0,
                    Thread.currentThread().threadId(), Thread.currentThread().getName(),
                    RejectCode.TICK_BUDGET_EXHAUSTED.text()));
                if (item.lease() != null) {
                    arena.release(item.lease(), true);
                }
            }
        }
        int totalDropped = drained.size() + fastDropped;
        if (totalDropped > 0) {
            readings.noteQueueDepth(queued());
        }
        return totalDropped;
    }

    private int queued() {
        return Math.max(0, inFlight.get() - running.get());
    }

    Stock stock() {
        return new Stock(queued(), running.get(), inFlight.get(), spec.queueCap(), tokens.size(),
            active.get());
    }

    /** Retires one worker after a hard fault and shrinks the pool. */
    public boolean shrink(int index) {
        // A fault can retire a worker concurrently with an explicit shrink.
        Thread[] snapshot = threads.toArray(Thread[]::new);
        if (index >= 0 && index < snapshot.length) {
            retire(snapshot[index]);
        }
        return active.get() > 0;
    }

    public int count() {
        return spec.count();
    }

    public int alive() {
        return active.get();
    }

    public int queueDepth() {
        return queued();
    }

    public List<ThreadClass> threadClasses() {
        return List.copyOf(threadClasses);
    }

    public boolean accepting() {
        return accepting.get();
    }

    public Spec spec() {
        return spec;
    }

    /** The one-shot answer slot of a dispatched batch. The worker writes the outcome, and the merge
     * may write it first when the deadline passes. */
    public static final class WorkerHandle {

        private final long batchId;
        private final long batchEpoch;
        private final CompletableFuture<TaskOutcome> outcome = new CompletableFuture<>();

        /** Creates the handle of one batch. */
        public WorkerHandle(long batchId, long batchEpoch) {
            this.batchId = batchId;
            this.batchEpoch = batchEpoch;
        }

        public long batchId() {
            return batchId;
        }

        public long batchEpoch() {
            return batchEpoch;
        }

        /** Publishes an outcome if none was published yet. */
        public boolean complete(TaskOutcome result) {
            return outcome.complete(result);
        }

        public boolean isDone() {
            return outcome.isDone();
        }

        /** Waits for the outcome until the deadline. */
        public TaskOutcome await(long timeoutNanos) {
            if (outcome.isDone()) {
                return outcome.getNow(null);
            }
            try {
                return outcome.get(Math.max(0L, timeoutNanos), TimeUnit.NANOSECONDS);
            } catch (TimeoutException e) {
                return null;
            } catch (ExecutionException e) {
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        public TaskOutcome peek() {
            return outcome.getNow(null);
        }
    }
}
