/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveManifestVector;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkType;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Fixes premature {@code setUnsaved(false)} clearing in {@link ChunkMap#save}, parallelizes batch
 * {@link ChunkSerializer#write} encoding across {@link ChunkColdExecutor} during
 * {@link ChunkMap#saveAllChunks}, tracks six-level save watermarks ({@code PERSISTED} for periodic
 * saves and {@code DURABLE} after explicit flushes), and freezes five-category save manifests on
 * {@code save-all} and world close.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkMap.class)
public abstract class PrtsChunkDurableSaveMixin
        implements SaveParallelRuntime.ChunkMapIncrementalSaveBridge {

    @Unique
    private record ActiveSave(String worldId, ChunkAccess chunk, long targetRevision, long saveKey) {
    }

    @Shadow
    @Final
    public ServerLevel level;

    @Shadow
    public volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Shadow
    @Final
    private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    @Shadow
    @Final
    private Queue<Runnable> unloadQueue;

    @Shadow
    @Final
    private Long2LongMap chunkSaveCooldowns;

    @Shadow
    protected abstract boolean saveChunkIfNeeded(ChunkHolder holder);

    @Unique
    private boolean prts$skipChunkPassInIncrementalFinalize;

    @Override
    public void prts$setSkipChunkPassInIncrementalFinalize(boolean skip) {
        this.prts$skipChunkPassInIncrementalFinalize = skip;
    }

    @Override
    public long[] prts$snapshotChunkKeysForIncrementalSave() {
        return this.visibleChunkMap.keySet().toLongArray();
    }

    @Override
    public int prts$stepIncrementalAutoSave(long[] chunkKeys, int startIndex,
                                            int maxScan, int maxDirtyEncode) {
        if (chunkKeys == null || startIndex >= chunkKeys.length) {
            return chunkKeys == null ? 0 : chunkKeys.length;
        }
        int endScan = Math.min(chunkKeys.length, startIndex + Math.max(1, maxScan));
        int dirtyLimit = Math.max(1, maxDirtyEncode);
        long now = System.currentTimeMillis();
        List<ChunkHolder> readyHolders = new ArrayList<>(32);
        List<ChunkAccess> dirtyChunks = new ArrayList<>(dirtyLimit);
        int cursor = startIndex;
        for (; cursor < endScan && dirtyChunks.size() < dirtyLimit; cursor++) {
            long pos = chunkKeys[cursor];
            ChunkHolder holder = this.visibleChunkMap.get(pos);
            if (holder == null || !holder.wasAccessibleSinceLastSave() || !holder.isReadyForSaving()) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (!(chunk instanceof ImposterProtoChunk || chunk instanceof LevelChunk)) {
                continue;
            }
            if (now < this.chunkSaveCooldowns.getOrDefault(pos, -1L)) {
                continue;
            }
            readyHolders.add(holder);
            if (chunk.isUnsaved() && chunk.getPersistedStatus().getChunkType() == ChunkType.LEVELCHUNK) {
                dirtyChunks.add(chunk);
            }
        }
        if (readyHolders.isEmpty()) {
            return cursor;
        }
        boolean ownedCache = false;
        if (dirtyChunks.size() >= 2 && PRTS_PREBUILT_NBT.get() == null) {
            Map<Long, CompoundTag> cache = new HashMap<>(dirtyChunks.size() * 2);
            this.prts$parallelEncodeBatch(dirtyChunks, cache, true);
            PRTS_PREBUILT_NBT.set(cache);
            ownedCache = true;
        }
        try {
            for (int i = 0, rn = readyHolders.size(); i < rn; i++) {
                this.saveChunkIfNeeded(readyHolders.get(i));
            }
        } finally {
            if (ownedCache) {
                PRTS_PREBUILT_NBT.remove();
            }
        }
        return cursor;
    }

    @Unique
    private String prts$saveWorldId;

    @Unique
    private static final int PRTS_SAVE_WAVE_SIZE = 256;

    @Unique
    private static final int PRTS_UNLOAD_WAVE_SIZE = 32;

    @Unique
    private static final int PRTS_INCREMENTAL_SAVE_CAP = 6;

    @Unique
    private static final int PRTS_INCREMENTAL_SCAN_CAP = 32768;

    @Unique
    private static final long PRTS_INC_IDLE_BACKOFF_TICKS = 40L;

    @Unique
    private static final long PRTS_INC_ACTIVE_BACKOFF_TICKS = 4L;

    @Unique
    private static final GenericCancel PRTS_SAVE_NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

    @Unique
    private long prts$nextIncScanGameTime;

    @Unique
    private boolean prts$skipVanillaIncLoop;

    @Unique
    private int prts$incRemainingSaves = -1;

    @Unique
    private static final ThreadLocal<ActiveSave> PRTS_ACTIVE_SAVE = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<Map<Long, CompoundTag>> PRTS_PREBUILT_NBT = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<List<ChunkAccess>> PRTS_PREBUILT_QUEUE = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<int[]> PRTS_PREBUILT_CURSOR = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<LongOpenHashSet> PRTS_PREBUILT_QUEUED_KEYS = new ThreadLocal<>();

    @Unique
    private String prts$saveWorldId() {
        String id = this.prts$saveWorldId;
        if (id == null) {
            id = this.level.dimension().location().toString();
            this.prts$saveWorldId = id;
        }
        return id;
    }

    @Unique
    private void prts$parallelEncodeBatch(List<ChunkAccess> dirty, Map<Long, CompoundTag> targetCache) {
        this.prts$parallelEncodeBatch(dirty, targetCache, false);
    }

    @Unique
    private void prts$parallelEncodeBatch(List<ChunkAccess> dirty, Map<Long, CompoundTag> targetCache,
                                          boolean workerOnly) {
        int count = dirty.size();
        if (count < 2) {
            return;
        }
        CompoundTag[] encoded = new CompoundTag[count];
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool != null && pool.accepting() && pool.count() >= 2) {
            if (workerOnly) {
                AtomicInteger cursor = new AtomicInteger(0);
                AtomicInteger remaining = new AtomicInteger(count);
                CompletableFuture<Void> allDone = new CompletableFuture<>();
                int workers = Math.min(count, pool.count());
                int submitted = pool.submitFastFanout(workers, () -> {
                    int doneLocal = 0;
                    try {
                        int idx;
                        while ((idx = cursor.getAndIncrement()) < count) {
                            try {
                                encoded[idx] = ChunkSerializer.write(this.level, dirty.get(idx));
                            } catch (Throwable ignoredErr) {
                                // Main-thread save() falls back cleanly for mod block entities.
                            }
                            doneLocal++;
                        }
                    } finally {
                        if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                            allDone.complete(null);
                        }
                    }
                });
                if (submitted > 0) {
                    WorkerPool.awaitFuture(allDone);
                } else {
                    for (int i = 0; i < count; i++) {
                        try {
                            encoded[i] = ChunkSerializer.write(this.level, dirty.get(i));
                        } catch (Throwable ignoredErr) {
                        }
                    }
                }
            } else {
                pool.parallelFor(count, 1, (from, to) -> {
                    for (int i = from; i < to; i++) {
                        try {
                            encoded[i] = ChunkSerializer.write(this.level, dirty.get(i));
                        } catch (Throwable ignored) {
                            // Main-thread save() falls back cleanly for mod block entities.
                        }
                    }
                });
            }
        } else {
            AtomicInteger cursor = new AtomicInteger();
            int cpus = Math.max(2, Runtime.getRuntime().availableProcessors());
            int workerCap = Math.max(2, Math.min(16, cpus / 2));
            int workers = Math.min(count - 1, workerCap);
            ExecutorService ioPool = Util.ioPool();
            int launched = 0;
            CountDownLatch latch = new CountDownLatch(workers);
            if (ioPool != null && !ioPool.isShutdown() && !ioPool.isTerminated()) {
                for (int w = 0; w < workers; w++) {
                    try {
                        ioPool.execute(() -> {
                            try {
                                int idx;
                                while ((idx = cursor.getAndIncrement()) < count) {
                                    try {
                                        encoded[idx] = ChunkSerializer.write(this.level, dirty.get(idx));
                                    } catch (Throwable ignored) {
                                        // Main-thread save() falls back cleanly for mod block entities.
                                    }
                                }
                            } finally {
                                latch.countDown();
                            }
                        });
                        launched++;
                    } catch (Throwable rejected) {
                        latch.countDown();
                        break;
                    }
                }
            }
            for (int remaining = launched; remaining < workers; remaining++) {
                latch.countDown();
            }
            int idx;
            while ((idx = cursor.getAndIncrement()) < count) {
                try {
                    encoded[idx] = ChunkSerializer.write(this.level, dirty.get(idx));
                } catch (Throwable ignored) {
                    // Main-thread save() handles serialization and error reporting.
                }
            }
            boolean interrupted = false;
            while (true) {
                try {
                    latch.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        for (int i = 0; i < count; i++) {
            if (encoded[i] != null) {
                targetCache.put(dirty.get(i).getPos().toLong(), encoded[i]);
            }
        }
        SaveParallelRuntime.instance().noteParallelSerializeBatch();
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$parallelEncodeDirtyChunks(boolean flush, CallbackInfo ci) {
        this.prts$nextIncScanGameTime = 0L;
        this.prts$skipVanillaIncLoop = false;
        this.prts$incRemainingSaves = -1;
        if (!flush && this.prts$skipChunkPassInIncrementalFinalize) {
            ci.cancel();
            return;
        }
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        long now = flush ? 0L : System.currentTimeMillis();
        List<ChunkAccess> dirty = new ArrayList<>();
        for (ChunkHolder holder : this.visibleChunkMap.values()) {
            if (!holder.wasAccessibleSinceLastSave()) {
                continue;
            }
            if (!flush && (!holder.isReadyForSaving()
                    || now < this.chunkSaveCooldowns.getOrDefault(holder.getPos().toLong(), -1L))) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk != null && chunk.isUnsaved()
                && chunk.getPersistedStatus().getChunkType() == ChunkType.LEVELCHUNK) {
                dirty.add(chunk);
            }
        }
        if (dirty.size() < 2) {
            return;
        }
        int firstBatch = Math.min(dirty.size(), PRTS_SAVE_WAVE_SIZE);
        Map<Long, CompoundTag> cache = new HashMap<>(firstBatch * 2);
        this.prts$parallelEncodeBatch(dirty.subList(0, firstBatch), cache);
        PRTS_PREBUILT_NBT.set(cache);
        if (firstBatch < dirty.size()) {
            PRTS_PREBUILT_QUEUE.set(dirty);
            PRTS_PREBUILT_CURSOR.set(new int[]{firstBatch});
            LongOpenHashSet queuedKeys = new LongOpenHashSet(dirty.size() - firstBatch);
            for (int i = firstBatch, n = dirty.size(); i < n; i++) {
                queuedKeys.add(dirty.get(i).getPos().toLong());
            }
            PRTS_PREBUILT_QUEUED_KEYS.set(queuedKeys);
        }
    }

    @Inject(method = "processUnloads",
        at = @At(value = "FIELD",
            target = "Lnet/minecraft/server/level/ChunkMap;unloadQueue:Ljava/util/Queue;",
            opcode = Opcodes.GETFIELD,
            ordinal = 0),
        require = 1)
    private void prts$parallelEncodePendingUnloads(BooleanSupplier hasMoreTime, CallbackInfo ci,
                                                   @Share("prts$ownedUnloadCache") LocalBooleanRef ownedCache,
                                                   @Share("prts$unloadPollCap") LocalIntRef pollCap) {
        if (!KernelSettings.chunkParallelFast()) {
            pollCap.set(Integer.MAX_VALUE);
            return;
        }
        if (this.unloadQueue.isEmpty()) {
            pollCap.set(0);
            return;
        }
        int pendingSize = this.pendingUnloads.size();
        pollCap.set(Math.max(2048, pendingSize * 2));
        int queueSize = this.unloadQueue.size();
        if (queueSize < 2) {
            return;
        }
        boolean hasBudget = hasMoreTime.getAsBoolean();
        int forced = Math.max(0, queueSize - 2000);
        if (forced == 0 && !hasBudget) {
            return;
        }
        int waveCap = forced > 0
            ? Math.min(PRTS_SAVE_WAVE_SIZE, Math.max(PRTS_UNLOAD_WAVE_SIZE, forced))
            : Math.min(queueSize, PRTS_UNLOAD_WAVE_SIZE);
        int limit = forced > PRTS_UNLOAD_WAVE_SIZE ? Math.min(queueSize, Math.max(waveCap, forced)) : waveCap;
        Map<Long, CompoundTag> existing = PRTS_PREBUILT_NBT.get();
        List<ChunkAccess> dirty = new ArrayList<>(Math.min(limit, PRTS_SAVE_WAVE_SIZE));
        for (ChunkHolder holder : this.pendingUnloads.values()) {
            if (dirty.size() >= limit) {
                break;
            }
            if (!holder.isReadyForSaving()) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk == null || !chunk.isUnsaved() || chunk instanceof ImposterProtoChunk) {
                continue;
            }
            if (existing != null && existing.containsKey(chunk.getPos().toLong())) {
                continue;
            }
            dirty.add(chunk);
        }
        if (dirty.size() < 2) {
            return;
        }
        int firstBatch = Math.min(dirty.size(), waveCap);
        Map<Long, CompoundTag> cache = existing;
        if (cache == null) {
            cache = new HashMap<>(firstBatch * 2);
            PRTS_PREBUILT_NBT.set(cache);
            ownedCache.set(true);
        }
        this.prts$parallelEncodeBatch(dirty.subList(0, firstBatch), cache,
            !WorkerPool.hostStealParallelWorkEnabled());
        if (firstBatch < dirty.size()) {
            PRTS_PREBUILT_QUEUE.set(dirty);
            PRTS_PREBUILT_CURSOR.set(new int[]{firstBatch});
            LongOpenHashSet queuedKeys = new LongOpenHashSet(dirty.size() - firstBatch);
            for (int i = firstBatch, n = dirty.size(); i < n; i++) {
                queuedKeys.add(dirty.get(i).getPos().toLong());
            }
            PRTS_PREBUILT_QUEUED_KEYS.set(queuedKeys);
            ownedCache.set(true);
        }
    }

    // Prevent saveAllChunks's processUnloads(() -> true) from spinning infinitely when a chunk
    // with generationRefCount > 0 and completed saveSync re-enqueues itself into unloadQueue.
    @WrapOperation(method = "processUnloads", at = @At(value = "INVOKE",
        target = "Ljava/util/Queue;poll()Ljava/lang/Object;"))
    private Object prts$boundUnloadQueuePolls(Queue<?> queue, Operation<Object> original,
                                              @Share("prts$unloadPollCap") LocalIntRef pollCap) {
        int remaining = pollCap.get();
        if (remaining <= 0) {
            return null;
        }
        pollCap.set(remaining - 1);
        return original.call(queue);
    }

    // Throttle unloadQueue and incremental-save budget checks: reuse a true result for 31
    // consecutive iterations so large worlds do not invoke MinecraftServer.haveTime() per holder.
    @WrapOperation(method = "processUnloads", at = @At(value = "INVOKE",
        target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z", ordinal = 1))
    private boolean prts$throttleUnloadQueueBudgetCheck(
            BooleanSupplier hasMoreTime, Operation<Boolean> original,
            @Share("prts$unloadTimeBudget") LocalIntRef unloadTimeBudget) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(hasMoreTime);
        }
        int cached = unloadTimeBudget.get();
        if (cached > 0) {
            unloadTimeBudget.set(cached - 1);
            return true;
        }
        boolean hasTime = original.call(hasMoreTime);
        if (hasTime) {
            unloadTimeBudget.set(31);
        }
        return hasTime;
    }

    @WrapOperation(method = "processUnloads", at = @At(value = "INVOKE",
        target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z", ordinal = 2))
    private boolean prts$throttleIncrementalSaveBudgetCheck(
            BooleanSupplier hasMoreTime, Operation<Boolean> original,
            @Share("prts$timeCheckBudget") LocalIntRef timeCheckBudget) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(hasMoreTime);
        }
        if (this.prts$skipVanillaIncLoop || this.prts$incRemainingSaves == 0) {
            return false;
        }
        int cached = timeCheckBudget.get();
        if (cached > 0) {
            timeCheckBudget.set(cached - 1);
            return true;
        }
        boolean hasTime = original.call(hasMoreTime);
        if (hasTime) {
            timeCheckBudget.set(31);
        }
        return hasTime;
    }

    @Inject(method = "processUnloads",
        at = @At(value = "FIELD",
            target = "Lnet/minecraft/server/level/ChunkMap;visibleChunkMap:Lit/unimi/dsi/fastutil/longs/Long2ObjectLinkedOpenHashMap;",
            opcode = Opcodes.GETFIELD,
            ordinal = 0),
        require = 1)
    private void prts$parallelEncodeIncrementalSaves(BooleanSupplier hasMoreTime, CallbackInfo ci,
                                                     @Share("prts$ownedUnloadCache") LocalBooleanRef ownedCache) {
        this.prts$skipVanillaIncLoop = false;
        this.prts$incRemainingSaves = -1;
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        long gameTime = this.level.getGameTime();
        long backoffRemaining = this.prts$nextIncScanGameTime - gameTime;
        if (backoffRemaining > 0L && backoffRemaining <= PRTS_INC_IDLE_BACKOFF_TICKS) {
            this.prts$skipVanillaIncLoop = true;
            return;
        }
        if (!hasMoreTime.getAsBoolean()) {
            return;
        }
        Map<Long, CompoundTag> existing = PRTS_PREBUILT_NBT.get();
        long now = System.currentTimeMillis();
        List<ChunkAccess> dirty = new ArrayList<>(PRTS_INCREMENTAL_SAVE_CAP);
        int scanned = 0;
        boolean completedFullScan = true;
        for (ChunkHolder holder : this.visibleChunkMap.values()) {
            if (++scanned > PRTS_INCREMENTAL_SCAN_CAP) {
                completedFullScan = false;
                break;
            }
            if (!holder.wasAccessibleSinceLastSave()) {
                continue;
            }
            long posLong = holder.getPos().toLong();
            if (now < this.chunkSaveCooldowns.getOrDefault(posLong, -1L)) {
                continue;
            }
            if (!holder.isReadyForSaving()) {
                continue;
            }
            if (existing != null && existing.containsKey(posLong)) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (!(chunk instanceof LevelChunk || chunk instanceof ImposterProtoChunk)) {
                continue;
            }
            if (!chunk.isUnsaved()) {
                holder.refreshAccessibility();
                continue;
            }
            dirty.add(chunk);
            if (dirty.size() >= PRTS_INCREMENTAL_SAVE_CAP) {
                completedFullScan = false;
                break;
            }
        }
        if (dirty.isEmpty()) {
            this.prts$skipVanillaIncLoop = true;
            if (completedFullScan) {
                this.prts$nextIncScanGameTime = gameTime + PRTS_INC_IDLE_BACKOFF_TICKS;
            }
            return;
        }
        this.prts$incRemainingSaves = dirty.size();
        if (completedFullScan) {
            this.prts$nextIncScanGameTime = gameTime + PRTS_INC_IDLE_BACKOFF_TICKS;
        } else {
            this.prts$nextIncScanGameTime = gameTime + PRTS_INC_ACTIVE_BACKOFF_TICKS;
        }
        if (dirty.size() < 2) {
            return;
        }
        Map<Long, CompoundTag> cache = existing;
        if (cache == null) {
            cache = new HashMap<>(dirty.size() * 2);
            PRTS_PREBUILT_NBT.set(cache);
            ownedCache.set(true);
        }
        this.prts$parallelEncodeBatch(dirty, cache, false);
    }

    @Inject(method = "processUnloads", at = @At("RETURN"), require = 1)
    private void prts$clearUnloadPrebuiltNbt(BooleanSupplier hasMoreTime, CallbackInfo ci,
                                             @Share("prts$ownedUnloadCache") LocalBooleanRef ownedCache) {
        this.prts$skipVanillaIncLoop = false;
        this.prts$incRemainingSaves = -1;
        if (ownedCache.get()) {
            PRTS_PREBUILT_NBT.remove();
            PRTS_PREBUILT_QUEUE.remove();
            PRTS_PREBUILT_CURSOR.remove();
            PRTS_PREBUILT_QUEUED_KEYS.remove();
        }
    }

    @Inject(method = "saveAllChunks", at = @At("RETURN"), require = 1)
    private void prts$finalizeDurableSaveAll(boolean flush, CallbackInfo ci) {
        PRTS_PREBUILT_NBT.remove();
        PRTS_PREBUILT_QUEUE.remove();
        PRTS_PREBUILT_CURSOR.remove();
        PRTS_PREBUILT_QUEUED_KEYS.remove();
        if (!KernelSettings.chunkParallel() || !flush) {
            return;
        }
        String worldId = this.prts$saveWorldId();
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markDurableFlush(worldId);
        runtime.freezeManifest(
            worldId,
            SaveManifestVector.EntryPoint.SAVE_ALL,
            this.level.getGameTime(),
            this.visibleChunkMap.size(),
            this.level.getEntities().getAll().spliterator().estimateSize() == Long.MAX_VALUE
                ? 0L : this.level.getEntities().getAll().spliterator().estimateSize(),
            this.visibleChunkMap.size(),
            1L,
            1L);
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setUnsaved(Z)V"))
    private void prts$deferClearUnsavedUntilEncoded(ChunkAccess chunk, boolean unsaved,
                                                    Operation<Void> original) {
        if (!KernelSettings.chunkParallel() || unsaved) {
            original.call(chunk, unsaved);
            return;
        }
        String worldId = this.prts$saveWorldId();
        long targetRev = ((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision();
        long saveKey = SaveParallelRuntime.instance().beginSave(worldId, chunk.getPos().toLong(), targetRev);
        PRTS_ACTIVE_SAVE.set(new ActiveSave(worldId, chunk, targetRev, saveKey));
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/storage/ChunkSerializer;write(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;)Lnet/minecraft/nbt/CompoundTag;"))
    private CompoundTag prts$usePrebuiltChunkNbt(ServerLevel serverLevel, ChunkAccess chunk,
                                                 Operation<CompoundTag> original) {
        Map<Long, CompoundTag> prebuilt = PRTS_PREBUILT_NBT.get();
        long key = chunk.getPos().toLong();
        CompoundTag tag = prebuilt == null ? null : prebuilt.remove(key);
        if (tag == null && prebuilt != null) {
            LongOpenHashSet queuedKeys = PRTS_PREBUILT_QUEUED_KEYS.get();
            List<ChunkAccess> queue = PRTS_PREBUILT_QUEUE.get();
            int[] cursor = PRTS_PREBUILT_CURSOR.get();
            if (queuedKeys != null && queuedKeys.contains(key)
                && queue != null && cursor != null && cursor[0] < queue.size()) {
                while (tag == null && cursor[0] < queue.size()) {
                    if (prebuilt.size() >= PRTS_SAVE_WAVE_SIZE * 2) {
                        prebuilt.clear();
                    }
                    int start = cursor[0];
                    int end = Math.min(queue.size(), start + PRTS_SAVE_WAVE_SIZE);
                    for (int i = start; i < end; i++) {
                        queuedKeys.remove(queue.get(i).getPos().toLong());
                    }
                    this.prts$parallelEncodeBatch(queue.subList(start, end), prebuilt);
                    cursor[0] = end;
                    tag = prebuilt.remove(key);
                }
            }
        }
        if (tag == null) {
            tag = original.call(serverLevel, chunk);
        }
        if (this.prts$incRemainingSaves > 0) {
            this.prts$incRemainingSaves--;
        }
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        if (active != null) {
            SaveParallelRuntime.instance().markEncoded(active.worldId(), active.saveKey());
        }
        return tag;
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;write(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> prts$trackWatermarkAndRetention(
            ChunkMap instance, ChunkPos pos, CompoundTag tag,
            Operation<CompletableFuture<Void>> original) {
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        CompletableFuture<Void> future = original.call(instance, pos, tag);
        if (active == null) {
            return future;
        }
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markOsAccepted(active.worldId(), active.saveKey());
        ChunkAccess chunk = active.chunk();
        if (((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision() == active.targetRevision()) {
            chunk.setUnsaved(false);
        }
        future.whenComplete((ignored, error) -> {
            if (error == null) {
                runtime.markPersisted(active.worldId(), active.saveKey());
            } else {
                runtime.markFailed(active.worldId(), active.saveKey(), error);
                chunk.setUnsaved(true);
            }
        });
        return future;
    }

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("RETURN"), require = 1)
    private void prts$clearActiveSaveContext(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        if (active != null) {
            PRTS_ACTIVE_SAVE.remove();
            if (!Boolean.TRUE.equals(cir.getReturnValue())
                && chunk.getPersistedStatus().getChunkType() != ChunkType.LEVELCHUNK) {
                chunk.setUnsaved(false);
            }
        }
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void prts$unloadConsistencyBeforeClose(CallbackInfo ci) {
        SaveParallelRuntime.instance().noteWorldClosing(this.prts$saveWorldId());
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        String worldId = this.prts$saveWorldId();
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markDurableFlush(worldId);
        runtime.freezeManifest(
            worldId,
            SaveManifestVector.EntryPoint.UNLOAD,
            this.level.getGameTime(),
            this.visibleChunkMap.size(),
            0L,
            this.visibleChunkMap.size(),
            1L,
            1L);
    }

    @Inject(method = "close", at = @At("RETURN"), require = 1)
    private void prts$releaseSaveRuntimeAfterClose(CallbackInfo ci) {
        SaveParallelRuntime.instance().unloadWorld(this.prts$saveWorldId());
    }
}
