/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.CallerAssistedBatch;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.PrebuiltChunkBatch;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveManifestVector;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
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
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Batches chunk serialization and retains edits made after the saved revision.
 *
 * <p>Cached tags stay local to one save pass. The host validates them before writing and advances
 * the save watermark only after the corresponding storage operation.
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
            var cache = new PrebuiltChunkBatch<ChunkAccess, CompoundTag>(dirtyChunks.size());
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
    private static final int PRTS_UNLOAD_WAVE_SIZE = 8;

    @Unique
    private static final int PRTS_INCREMENTAL_SAVE_CAP = 6;

    @Unique
    private static final int PRTS_INCREMENTAL_SCAN_CAP = 32768;

    @Unique
    private static final long PRTS_INC_IDLE_BACKOFF_TICKS = 40L;

    @Unique
    private static final long PRTS_INC_ACTIVE_BACKOFF_TICKS = 4L;

    @Unique
    private long prts$nextIncScanGameTime;

    @Unique
    private boolean prts$skipVanillaIncLoop;

    @Unique
    private int prts$incRemainingSaves = -1;

    @Unique
    private static final ThreadLocal<PrebuiltChunkBatch<ChunkAccess, CompoundTag>> PRTS_PREBUILT_NBT =
        new ThreadLocal<>();

    @WrapMethod(method = "saveAllChunks(Z)V")
    private void prts$scopeSaveAll(boolean flush, Operation<Void> original) {
        this.prts$runSavePass(original, flush);
    }

    @WrapMethod(method = "processUnloads(Ljava/util/function/BooleanSupplier;)V")
    private void prts$scopeUnloads(BooleanSupplier hasMoreTime, Operation<Void> original) {
        this.prts$runSavePass(original, hasMoreTime);
    }

    @Unique
    private void prts$runSavePass(Operation<Void> original, Object argument) {
        // Plugins can save another world before this pass reaches its RETURN injection.
        var outer = PRTS_PREBUILT_NBT.get();
        boolean skip = this.prts$skipVanillaIncLoop;
        int remaining = this.prts$incRemainingSaves;
        if (outer != null) {
            PRTS_PREBUILT_NBT.remove();
        }
        try {
            original.call(argument);
        } finally {
            this.prts$skipVanillaIncLoop = skip;
            this.prts$incRemainingSaves = remaining;
            if (outer == null) {
                PRTS_PREBUILT_NBT.remove();
            } else {
                PRTS_PREBUILT_NBT.set(outer);
            }
        }
    }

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
    private void prts$parallelEncodeBatch(List<ChunkAccess> dirty,
                                          PrebuiltChunkBatch<ChunkAccess, CompoundTag> cache,
                                          boolean workerOnly) {
        int count = dirty.size();
        if (count < 2) {
            return;
        }
        long[] revisions = new long[count];
        CompoundTag[] encoded = new CompoundTag[count];
        WorkerPool.RangeTask encode = (from, to) -> {
            for (int i = from; i < to; i++) {
                ChunkAccess chunk = dirty.get(i);
                revisions[i] = ((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision();
                try {
                    encoded[i] = ChunkSerializer.write(this.level, chunk);
                } catch (Exception ignored) {
                    // The host serializer handles modded chunks that require the server thread.
                }
            }
        };
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool != null && pool.accepting() && pool.count() >= 2) {
            try {
                if (workerOnly && !(Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread)) {
                    if (count <= 8) {
                        AtomicInteger remaining = new AtomicInteger(count);
                        for (int i = 0; i < count; i++) {
                            final int idx = i;
                            Runnable task = () -> {
                                try {
                                    encode.run(idx, idx + 1);
                                } finally {
                                    remaining.decrementAndGet();
                                }
                            };
                            if (!pool.submitFast(task, remaining::decrementAndGet)) {
                                remaining.decrementAndGet();
                            }
                        }
                        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitCondition(
                            () -> remaining.get() == 0, null, true);
                    } else {
                        pool.launchRanges(count, 1, pool.count(), encode).awaitAfter(null, false, null, 0L);
                    }
                } else {
                    pool.parallelFor(count, 1, encode);
                }
            } catch (CancellationException ignored) {
                // The range barrier has drained all writers. Missing tags fall back to host serialization.
            }
        } else {
            AtomicInteger cursor = new AtomicInteger();
            int cpus = Math.max(2, Runtime.getRuntime().availableProcessors());
            int workerCap = Math.max(2, Math.min(16, cpus / 2));
            int workers = Math.min(count - 1, workerCap);
            CallerAssistedBatch.run(Util.ioPool(), workers, () -> {
                int idx;
                while ((idx = cursor.getAndIncrement()) < count) {
                    encode.run(idx, idx + 1);
                }
            });
        }
        for (int i = 0; i < count; i++) {
            if (encoded[i] != null) {
                cache.put(dirty.get(i), revisions[i], encoded[i]);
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
        var cache = new PrebuiltChunkBatch<ChunkAccess, CompoundTag>(firstBatch);
        this.prts$parallelEncodeBatch(dirty.subList(0, firstBatch), cache, false);
        PRTS_PREBUILT_NBT.set(cache);
        if (firstBatch < dirty.size()) {
            cache.queueTail(dirty, firstBatch);
        }
    }

    @Inject(method = "processUnloads",
        at = @At(value = "FIELD",
            target = "Lnet/minecraft/server/level/ChunkMap;unloadQueue:Ljava/util/Queue;",
            opcode = Opcodes.GETFIELD,
            ordinal = 0),
        require = 1)
    private void prts$parallelEncodePendingUnloads(BooleanSupplier hasMoreTime, CallbackInfo ci,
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
        PrebuiltChunkBatch<ChunkAccess, CompoundTag> existing = PRTS_PREBUILT_NBT.get();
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
            if (existing != null && existing.contains(chunk)) {
                continue;
            }
            dirty.add(chunk);
        }
        if (dirty.size() < 2) {
            return;
        }
        int firstBatch = Math.min(dirty.size(), waveCap);
        PrebuiltChunkBatch<ChunkAccess, CompoundTag> cache = existing;
        if (cache == null) {
            cache = new PrebuiltChunkBatch<>(firstBatch);
            PRTS_PREBUILT_NBT.set(cache);
        }
        this.prts$parallelEncodeBatch(dirty.subList(0, firstBatch), cache,
            !WorkerPool.hostStealParallelWorkEnabled());
        if (firstBatch < dirty.size()) {
            cache.queueTail(dirty, firstBatch);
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

    // Throttle toDrop, unloadQueue, and incremental-save budget checks: reuse a true result for 31
    // consecutive iterations so large worlds do not invoke MinecraftServer.haveTime() per holder.
    @WrapOperation(method = "processUnloads", at = @At(value = "INVOKE",
        target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z", ordinal = 0))
    private boolean prts$throttleToDropBudgetCheck(
            BooleanSupplier hasMoreTime, Operation<Boolean> original,
            @Share("prts$toDropTimeBudget") LocalIntRef toDropTimeBudget) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(hasMoreTime);
        }
        int cached = toDropTimeBudget.get();
        if (cached > 0) {
            toDropTimeBudget.set(cached - 1);
            return true;
        }
        boolean hasTime = original.call(hasMoreTime);
        if (hasTime) {
            toDropTimeBudget.set(31);
        }
        return hasTime;
    }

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
    private void prts$parallelEncodeIncrementalSaves(BooleanSupplier hasMoreTime, CallbackInfo ci) {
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
        PrebuiltChunkBatch<ChunkAccess, CompoundTag> existing = PRTS_PREBUILT_NBT.get();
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
            ChunkAccess chunk = holder.getLatestChunk();
            if (existing != null && existing.contains(chunk)) {
                continue;
            }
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
            // A clean prefix says nothing about the tail. Preserve the time-bounded vanilla pass.
            this.prts$skipVanillaIncLoop = completedFullScan;
            this.prts$nextIncScanGameTime = gameTime
                + (completedFullScan ? PRTS_INC_IDLE_BACKOFF_TICKS : PRTS_INC_ACTIVE_BACKOFF_TICKS);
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
        PrebuiltChunkBatch<ChunkAccess, CompoundTag> cache = existing;
        if (cache == null) {
            cache = new PrebuiltChunkBatch<>(dirty.size());
            PRTS_PREBUILT_NBT.set(cache);
        }
        this.prts$parallelEncodeBatch(dirty, cache, false);
    }

    @Inject(method = "processUnloads", at = @At("RETURN"), require = 1)
    private void prts$clearUnloadPrebuiltNbt(BooleanSupplier hasMoreTime, CallbackInfo ci) {
        this.prts$skipVanillaIncLoop = false;
        this.prts$incRemainingSaves = -1;
        PRTS_PREBUILT_NBT.remove();
    }

    @Inject(method = "saveAllChunks", at = @At("RETURN"), require = 1)
    private void prts$finalizeDurableSaveAll(boolean flush, CallbackInfo ci) {
        PRTS_PREBUILT_NBT.remove();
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
    private void prts$deferClearUnsavedUntilEncoded(
            ChunkAccess chunk, boolean unsaved, Operation<Void> original,
            @Share("prts$activeSave") LocalRef<ActiveSave> current) {
        if (!KernelSettings.chunkParallel() || unsaved) {
            original.call(chunk, unsaved);
            return;
        }
        String worldId = this.prts$saveWorldId();
        long targetRev = ((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision();
        // Vanilla can reject a proto chunk before it ever calls the serializer.
        current.set(new ActiveSave(worldId, chunk, targetRev, 0L));
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/storage/ChunkSerializer;write(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;)Lnet/minecraft/nbt/CompoundTag;"))
    private CompoundTag prts$usePrebuiltChunkNbt(
            ServerLevel serverLevel, ChunkAccess chunk, Operation<CompoundTag> original,
            @Share("prts$activeSave") LocalRef<ActiveSave> current) {
        ActiveSave active = current.get();
        if (active != null) {
            long key = SaveParallelRuntime.instance()
                .beginSave(active.worldId(), chunk.getPos().toLong(), active.targetRevision());
            active = new ActiveSave(active.worldId(), chunk, active.targetRevision(), key);
            current.set(active);
        }
        PrebuiltChunkBatch<ChunkAccess, CompoundTag> prebuilt = PRTS_PREBUILT_NBT.get();
        CompoundTag tag = null;
        if (prebuilt != null) {
            var revision = (SaveParallelRuntime.DirtyRevision) (Object) chunk;
            tag = prebuilt.take(chunk, revision.prts$dirtyRevision());
            while (tag == null) {
                List<ChunkAccess> wave = prebuilt.nextWave(chunk, PRTS_SAVE_WAVE_SIZE);
                if (wave.isEmpty()) {
                    break;
                }
                this.prts$parallelEncodeBatch(wave, prebuilt, !WorkerPool.hostStealParallelWorkEnabled());
                tag = prebuilt.take(chunk, revision.prts$dirtyRevision());
            }
        }
        if (tag == null) {
            tag = original.call(serverLevel, chunk);
        }
        if (this.prts$incRemainingSaves > 0) {
            this.prts$incRemainingSaves--;
        }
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
            Operation<CompletableFuture<Void>> original,
            @Share("prts$activeSave") LocalRef<ActiveSave> current) {
        ActiveSave active = current.get();
        CompletableFuture<Void> future = original.call(instance, pos, tag);
        if (active == null) {
            return future;
        }
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markOsAccepted(active.worldId(), active.saveKey());
        ChunkAccess chunk = active.chunk();
        ((SaveParallelRuntime.DirtyRevision) (Object) chunk)
            .prts$clearIfCurrent(active.targetRevision(), chunk::setUnsaved);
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
    private void prts$clearActiveSaveContext(
            ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir,
            @Share("prts$activeSave") LocalRef<ActiveSave> current) {
        ActiveSave active = current.get();
        if (active == null || Boolean.TRUE.equals(cir.getReturnValue())) {
            return;
        }
        if (active.saveKey() != 0L) {
            // ChunkMap catches synchronous serialization and write failures and returns false.
            SaveParallelRuntime.instance().markFailed(active.worldId(), active.saveKey(),
                new java.io.IOException("Chunk save returned false after encoding began"));
        } else if (chunk.getPersistedStatus().getChunkType() != ChunkType.LEVELCHUNK) {
            ((SaveParallelRuntime.DirtyRevision) (Object) chunk)
                .prts$clearIfCurrent(active.targetRevision(), chunk::setUnsaved);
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
