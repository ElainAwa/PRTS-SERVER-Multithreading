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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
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
import java.util.concurrent.locks.ReentrantReadWriteLock;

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
        volatile boolean retired;

        PrtsWorkerThread(ThreadGroup group, Runnable target, String name) {
            super(group, target, name);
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
    private final Semaphore signals = new Semaphore(0);
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger running = new AtomicInteger();
    private final ReentrantReadWriteLock drainLock = new ReentrantReadWriteLock();
    private final AtomicLong newestEpoch = new AtomicLong();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean shuttingDown = new AtomicBoolean();
    private final Set<GenericCancel> tokens = ConcurrentHashMap.newKeySet();
    private final List<Thread> threads = new CopyOnWriteArrayList<>();
    private final List<ThreadClass> threadClasses = new CopyOnWriteArrayList<>();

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
        for (int index = 0; index < spec.count(); index++) {
            Thread thread = new PrtsWorkerThread(SERVER_THREAD_GROUP, this::work, spec.namePrefix() + index);
            if (contextClassLoader != null) {
                thread.setContextClassLoader(contextClassLoader);
            }
            thread.setDaemon(true);
            thread.setPriority(Math.max(Thread.MIN_PRIORITY, Math.min(priority, spec.priority())));
            threads.add(thread);
            threadClasses.add(new ThreadClass(threadClassOf(spec.namePrefix()), thread.getName(),
                HolderKind.KERNEL, 2, 0L));
            readings.noteThreadStarted();
            thread.start();
        }
        active.set(spec.count());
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
        tokens.add(token);
        Item item = new Item(batch, token, body, slot, lease, handle, null, null, null, Thread.currentThread());
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                tokens.remove(token);
                return null;
            }
            newestEpoch.accumulateAndGet(batch.batchEpoch(), Math::max);
            shards.computeIfAbsent(batch.task().worldId(), key -> new LinkedBlockingQueue<>()).offer(item);
            readings.noteQueueDepth(queued());
            signals.release();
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

    private static final GenericCancel PARALLEL_FOR_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

    /** Executes {@code [0, count)} across pool workers plus the calling thread using dynamic
     * chunk stealing and a work-count completion barrier, so the caller returns as soon as the
     * last real slice finishes without waiting for unstarted queued helper tasks. */
    public void parallelFor(int count, int minChunk, RangeTask task) {
        if (count <= 0) {
            return;
        }
        int chunk = Math.max(minChunk, (count + 47) / 48);
        int chunks = (count + chunk - 1) / chunk;
        int cap = Thread.currentThread() instanceof PrtsWorkerThread ? Math.max(12, count() - 3) : 24;
        int workers = Math.min(cap, Math.min(count() - 1, chunks - 1));
        if (workers <= 0 || !accepting()) {
            task.run(0, count);
            return;
        }
        AtomicInteger sliceCursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(chunks);
        CompletableFuture<Void> allDone = new CompletableFuture<>();
        java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure =
            new java.util.concurrent.atomic.AtomicReference<>();
        int submitted = submitGenericFanout(workers, ignored -> {
            int doneLocal = 0;
            try {
                int idx;
                while ((idx = sliceCursor.getAndIncrement()) < chunks) {
                    int from = idx * chunk;
                    task.run(from, Math.min(count, from + chunk));
                    doneLocal++;
                }
            } catch (Throwable t) {
                firstFailure.compareAndSet(null, t);
                doneLocal++;
                allDone.completeExceptionally(t);
                return;
            } finally {
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    allDone.complete(null);
                }
            }
        }, PARALLEL_FOR_CANCEL);
        int doneLocal = 0;
        try {
            int idx;
            while ((idx = sliceCursor.getAndIncrement()) < chunks) {
                int from = idx * chunk;
                task.run(from, Math.min(count, from + chunk));
                doneLocal++;
            }
        } catch (Throwable t) {
            firstFailure.compareAndSet(null, t);
            allDone.completeExceptionally(t);
            throw t;
        } finally {
            if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                allDone.complete(null);
            }
        }
        if (submitted > 0 && !allDone.isDone()) {
            awaitSingle(allDone);
        }
        Throwable failure = firstFailure.get();
        if (failure != null) {
            rethrowUnchecked(failure);
        }
    }

    /** Executes {@code [0, count)} using dynamic chunk stealing with a unique slot index in
     * {@code [0, slots)} per participating thread (slot 0 is always the calling thread) and a
     * work-count completion barrier. Returns the number of slots {@code slots <= maxSlots}. */
    public int parallelForIndexed(int count, int minChunk, int maxSlots, IndexedRangeTask task) {
        if (count <= 0) {
            return 0;
        }
        int chunk = Math.max(minChunk, (count + 47) / 48);
        int chunks = (count + chunk - 1) / chunk;
        int cap = Thread.currentThread() instanceof PrtsWorkerThread
            ? Math.min(Math.max(12, count() - 3), maxSlots - 1) : (maxSlots - 1);
        int workers = Math.min(cap, Math.min(count() - 1, chunks - 1));
        if (workers <= 0 || !accepting()) {
            task.run(0, 0, count);
            return 1;
        }
        AtomicInteger sliceCursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(chunks);
        CompletableFuture<Void> allDone = new CompletableFuture<>();
        java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure =
            new java.util.concurrent.atomic.AtomicReference<>();
        GenericJob[] jobs = new GenericJob[workers];
        for (int w = 0; w < workers; w++) {
            final int slot = w + 1;
            jobs[w] = ignored -> {
                int doneLocal = 0;
                try {
                    int idx;
                    while ((idx = sliceCursor.getAndIncrement()) < chunks) {
                        int from = idx * chunk;
                        task.run(slot, from, Math.min(count, from + chunk));
                        doneLocal++;
                    }
                } catch (Throwable t) {
                    firstFailure.compareAndSet(null, t);
                    doneLocal++;
                    allDone.completeExceptionally(t);
                    return;
                } finally {
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        allDone.complete(null);
                    }
                }
            };
        }
        int allocated = 1 + submitGenericBatch(jobs, PARALLEL_FOR_CANCEL);
        int doneLocal = 0;
        try {
            int idx;
            while ((idx = sliceCursor.getAndIncrement()) < chunks) {
                int from = idx * chunk;
                task.run(0, from, Math.min(count, from + chunk));
                doneLocal++;
            }
        } catch (Throwable t) {
            firstFailure.compareAndSet(null, t);
            allDone.completeExceptionally(t);
            throw t;
        } finally {
            if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                allDone.complete(null);
            }
        }
        if (allocated > 1 && !allDone.isDone()) {
            awaitSingle(allDone);
        }
        Throwable failure = firstFailure.get();
        if (failure != null) {
            rethrowUnchecked(failure);
        }
        return allocated;
    }

    private static void awaitSingle(CompletableFuture<Void> done) {
        awaitDoneWithPump(done, false);
    }

    /** Awaits {@code done} while pumping host or owned-chunk-cache read demands on the waiting
     * thread, preventing AB-BA deadlocks when either the server thread or a world-owner worker
     * awaits nested parallel tasks. Propagates any failure via {@link CompletableFuture#join()}. */
    public static void awaitFuture(CompletableFuture<?> done) {
        if (done == null) {
            return;
        }
        awaitDoneWithPump(done, true);
    }

    private static void awaitDoneWithPump(CompletableFuture<?> done, boolean propagateFailure) {
        if (done.isDone()) {
            if (propagateFailure) {
                done.join();
            }
            return;
        }
        boolean onWorker = Thread.currentThread() instanceof PrtsWorkerThread;
        Runnable pump = onWorker ? workerWaitPump : hostWaitPump;
        long deadline = System.nanoTime() + AWAIT_SPIN_NANOS;
        while (!done.isDone() && System.nanoTime() < deadline) {
            if (pump != null) {
                pump.run();
            }
            Thread.onSpinWait();
        }
        if (!done.isDone()) {
            if (pump != null) {
                Thread waiter = Thread.currentThread();
                done.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
                while (!done.isDone()) {
                    pump.run();
                    if (!done.isDone()) {
                        java.util.concurrent.locks.LockSupport.parkNanos(100_000L);
                    }
                }
            } else {
                try {
                    done.join();
                } catch (java.util.concurrent.CompletionException ignored) {
                    if (propagateFailure) {
                        throw ignored;
                    }
                }
                return;
            }
        }
        if (propagateFailure) {
            done.join();
        }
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

    /** Optional host-pump callback invoked while a non-worker (server) thread awaits futures in
     * {@link #joinAll} or {@link #awaitFuture}, preventing AB-BA deadlocks on host demands. */
    private static volatile Runnable hostWaitPump;

    /** Optional worker-pump callback invoked while a worker thread awaits nested futures,
     * servicing read demands for any chunk cache currently owned by that worker thread. */
    private static volatile Runnable workerWaitPump;

    /** Installs the host read/event pump executed during server-thread future waits. */
    public static void installHostWaitPump(Runnable pump) {
        hostWaitPump = pump;
    }

    /** Installs the owned-cache read pump executed during worker-thread nested future waits. */
    public static void installWorkerWaitPump(Runnable pump) {
        workerWaitPump = pump;
    }

    /** Waits for every future in {@code futures} using a brief bounded spin before blocking, so
     * short parallel slices avoid OS futex park/wakeup latency while servicing any host or
     * owned-cache read demands. */
    public static void joinAll(List<CompletableFuture<Void>> futures) {
        int n = futures.size();
        if (n == 0) {
            return;
        }
        boolean onWorker = Thread.currentThread() instanceof PrtsWorkerThread;
        Runnable pump = onWorker ? workerWaitPump : hostWaitPump;
        long deadline = 0L;
        for (int i = 0; i < n; i++) {
            CompletableFuture<Void> f = futures.get(i);
            if (!f.isDone()) {
                if (deadline == 0L) {
                    deadline = System.nanoTime() + AWAIT_SPIN_NANOS;
                }
                while (!f.isDone() && System.nanoTime() < deadline) {
                    if (pump != null) {
                        pump.run();
                    }
                    Thread.onSpinWait();
                }
                if (!f.isDone()) {
                    if (pump != null) {
                        Thread waiter = Thread.currentThread();
                        f.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
                        while (!f.isDone()) {
                            pump.run();
                            if (!f.isDone()) {
                                java.util.concurrent.locks.LockSupport.parkNanos(100_000L);
                            }
                        }
                    } else {
                        f.join();
                        continue;
                    }
                }
            }
            f.join();
        }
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
        tokens.add(token);
        CompletableFuture<Void> future = new CompletableFuture<>();
        Item item = genericItem(job, token, null, future);
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                tokens.remove(token);
                return null;
            }
            highPriorityQueue.offer(item);
            readings.noteQueueDepth(queued());
            signals.release();
        } finally {
            drainLock.readLock().unlock();
        }
        return new GenericHandle(future, token);
    }

    /** Submits a generic job into the same pool/threads and the same backpressure budget. */
    public GenericHandle submitGeneric(GenericJob job, GenericCancel token) {
        return submitGeneric(job, token, null);
    }

    /** Submits {@code copies} identical generic jobs under a single lock and semaphore release so
     * parallel waves avoid N separate futex wakeups. Returns the number of jobs actually admitted. */
    public int submitGenericFanout(int copies, GenericJob job, GenericCancel token) {
        if (copies <= 0 || job == null || token == null || !accepting.get() || active.get() <= 0) {
            return 0;
        }
        if (copies == 1) {
            return submitGeneric(job, token, null) != null ? 1 : 0;
        }
        int cap = spec.queueCap();
        int admitted = reserveInFlightUpTo(copies, cap);
        if (admitted <= 0) {
            return 0;
        }
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.addAndGet(-admitted);
                return 0;
            }
            tokens.add(token);
            for (int i = 0; i < admitted; i++) {
                genericQueue.offer(genericItem(job, token, null, new CompletableFuture<>()));
            }
            readings.noteQueueDepth(queued());
            signals.release(admitted);
            return admitted;
        } finally {
            drainLock.readLock().unlock();
        }
    }

    /** Submits a batch of distinct generic jobs under a single lock and semaphore release. */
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
            tokens.add(token);
            int offered = 0;
            for (int i = 0; i < admitted; i++) {
                GenericJob job = jobs[i];
                if (job != null) {
                    genericQueue.offer(genericItem(job, token, null, new CompletableFuture<>()));
                    offered++;
                }
            }
            if (offered < admitted) {
                inFlight.addAndGet(offered - admitted);
            }
            if (offered > 0) {
                readings.noteQueueDepth(queued());
                signals.release(offered);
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
        tokens.add(token);
        CompletableFuture<Void> future = new CompletableFuture<>();
        Item item = genericItem(job, token, afterRelease, future);
        drainLock.readLock().lock();
        try {
            if (!accepting.get()) {
                inFlight.decrementAndGet();
                tokens.remove(token);
                return null;
            }
            genericQueue.offer(item);
            readings.noteQueueDepth(queued());
            signals.release();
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
            tokens.add(first.token());
            tokens.add(second.token());
            genericQueue.add(left);
            genericQueue.add(right);
            readings.noteQueueDepth(queued());
            signals.release(2);
            return true;
        } finally {
            drainLock.writeLock().unlock();
        }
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
            tokens.remove(token);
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
            readings.noteQueueDepth(queued());
            signals.release();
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
                // A worker may already hold the last permit while waiting to poll.
                if (!signals.tryAcquire()) return null;
                running.incrementAndGet();
                return shard.poll();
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

    private static final long ADAPTIVE_SPIN_NANOS = 120_000L;
    private static final long WIDE_POOL_SPIN_NANOS = 35_000L;
    private static final long OVERSUBSCRIBED_SPIN_NANOS = 15_000L;

    /** Computes worker spin budget in nanoseconds, staying warm across intra-tick wave gaps when
     * dedicated cores are available while backing off when workers approach the CPU quota. */
    public static long spinBudgetNanos(int workerCount, int availableProcessors) {
        int oversubThreshold = Math.max(2, availableProcessors - 1);
        if (workerCount >= oversubThreshold) {
            return OVERSUBSCRIBED_SPIN_NANOS;
        }
        return workerCount >= 12 ? WIDE_POOL_SPIN_NANOS : ADAPTIVE_SPIN_NANOS;
    }

    private void work() {
        Thread self = Thread.currentThread();
        PrtsWorkerThread prtsSelf = self instanceof PrtsWorkerThread wt ? wt : null;
        long spinBudget = spinBudgetNanos(spec.count(), Runtime.getRuntime().availableProcessors());
        boolean recentlyActive = false;
        while (!shuttingDown.get()) {
            boolean acquired = signals.availablePermits() > 0 && signals.tryAcquire();
            if (!acquired && recentlyActive) {
                long spinDeadline = System.nanoTime() + spinBudget;
                int iter = 0;
                while (!shuttingDown.get()) {
                    Thread.onSpinWait();
                    if (signals.availablePermits() > 0 && signals.tryAcquire()) {
                        acquired = true;
                        break;
                    }
                    if ((++iter & 31) == 0 && System.nanoTime() >= spinDeadline) {
                        break;
                    }
                }
            }
            if (!acquired && !shuttingDown.get()) {
                try {
                    acquired = signals.tryAcquire(50L, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    self.interrupt();
                    return;
                }
            }
            if (shuttingDown.get()) {
                return;
            }
            if (!acquired) {
                recentlyActive = false;
                continue;
            }
            Item item = poll();
            if (item != null) {
                runItem(item, true);
                recentlyActive = true;
            } else {
                recentlyActive = false;
            }
            if (prtsSelf != null ? prtsSelf.retired : !threads.contains(self)) {
                return;
            }
        }
    }

    private Item poll() {
        drainLock.readLock().lock();
        try {
            Item urgent = highPriorityQueue.poll();
            if (urgent != null) {
                running.incrementAndGet();
                return urgent;
            }
            Item generic = genericQueue.poll();
            if (generic != null) {
                running.incrementAndGet();
                return generic;
            }
            for (LinkedBlockingQueue<Item> shard : shards.values()) {
                Item item = shard.poll();
                if (item != null) {
                    running.incrementAndGet();
                    return item;
                }
            }
            return null;
        } finally {
            drainLock.readLock().unlock();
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
            try {
                item.task().run();
            } catch (Throwable ignored) {
                // The ownership lease marks a task that never answered as pending, so the host
                // entry runs the row; a failed executor task must not kill the worker.
            } finally {
                inFlight.decrementAndGet();
                readings.noteQueueDepth(queued());
            }
            notifyReleased(item);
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
            tokens.remove(item.token());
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
        }
        if (threads.remove(thread)) {
            active.decrementAndGet();
            readings.noteThreadRetired();
        }
    }

    /** Stops the pool in the ordered steps shutdown uses everywhere: it refuses new work, cancels
     * every live token, drops what is still queued before effect, then waits a bounded time for the
     * bodies that already started. The stopDispatch flag is retained for source compatibility; a
     * shutdown always refuses new work. */
    public ShutdownReport shutdown(boolean stopDispatch, boolean awaitInFlight,
                                   long awaitTerminationMs) {
        accepting.set(false);
        int cancelled = 0;
        for (GenericCancel token : tokens) {
            if (token.cancel()) {
                cancelled++;
            }
        }
        int queuedDropped = drainQueued();
        if (awaitInFlight) {
            long deadline = System.nanoTime() + Math.max(0L, awaitTerminationMs) * 1_000_000L;
            while (running.get() > 0 && System.nanoTime() < deadline) {
                try {
                    Thread.sleep(2L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        int runningPending = running.get();
        shuttingDown.set(true);
        signals.release(threads.size() * 2 + spec.count());
        boolean terminated = true;
        for (Thread thread : threads) {
            try {
                thread.join(Math.max(1L, awaitTerminationMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (thread.isAlive()) {
                terminated = false;
            }
        }
        return new ShutdownReport(stopDispatch, cancelled, inFlight.get(), terminated,
            queuedDropped, runningPending);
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
        for (Item item : drained) {
            inFlight.decrementAndGet();
            if (item.token() != null) {
                item.token().cancel();
                tokens.remove(item.token());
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
        if (!drained.isEmpty()) {
            readings.noteQueueDepth(queued());
        }
        return drained.size();
    }

    private int queued() {
        return Math.max(0, inFlight.get() - running.get());
    }

    Stock stock() {
        return new Stock(queued(), running.get(), inFlight.get(), spec.queueCap(), tokens.size(),
            active.get());
    }

    /** Retires one worker after a hard fault and shrinks the pool. */
    public synchronized boolean shrink(int index) {
        if (index < 0 || index >= threads.size()) {
            return active.get() > 0;
        }
        Thread thread = threads.get(index);
        retire(thread);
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
