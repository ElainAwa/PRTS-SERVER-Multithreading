/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveManifestVector;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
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
public abstract class PrtsChunkDurableSaveMixin {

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

    @Unique
    private String prts$saveWorldId;

    @Unique
    private static final ThreadLocal<ActiveSave> PRTS_ACTIVE_SAVE = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<Map<Long, CompoundTag>> PRTS_PREBUILT_NBT = new ThreadLocal<>();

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
        int count = dirty.size();
        if (count < 2) {
            return;
        }
        CompoundTag[] encoded = new CompoundTag[count];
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
        for (int i = 0; i < count; i++) {
            if (encoded[i] != null) {
                targetCache.put(dirty.get(i).getPos().toLong(), encoded[i]);
            }
        }
        SaveParallelRuntime.instance().noteParallelSerializeBatch();
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), require = 1)
    private void prts$parallelEncodeDirtyChunks(boolean flush, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        List<ChunkAccess> dirty = new ArrayList<>();
        for (ChunkHolder holder : this.visibleChunkMap.values()) {
            if (!holder.wasAccessibleSinceLastSave()) {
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
        Map<Long, CompoundTag> cache = new HashMap<>(dirty.size() * 2);
        this.prts$parallelEncodeBatch(dirty, cache);
        PRTS_PREBUILT_NBT.set(cache);
    }

    @Inject(method = "processUnloads",
        at = @At(value = "FIELD",
            target = "Lnet/minecraft/server/level/ChunkMap;unloadQueue:Ljava/util/Queue;",
            opcode = Opcodes.GETFIELD,
            ordinal = 0),
        require = 1)
    private void prts$parallelEncodePendingUnloads(BooleanSupplier hasMoreTime, CallbackInfo ci,
                                                   @Share("prts$ownedUnloadCache") LocalBooleanRef ownedCache) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        int queueSize = this.unloadQueue.size();
        if (queueSize < 2) {
            return;
        }
        if (queueSize <= 2000 && !hasMoreTime.getAsBoolean()) {
            return;
        }
        int forced = Math.max(0, queueSize - 2000);
        int limit = Math.min(queueSize, Math.max(256, forced + 64));
        Map<Long, CompoundTag> existing = PRTS_PREBUILT_NBT.get();
        List<ChunkAccess> dirty = new ArrayList<>(Math.min(limit, 256));
        for (ChunkHolder holder : this.pendingUnloads.values()) {
            if (dirty.size() >= limit) {
                break;
            }
            if (!holder.isReadyForSaving()) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk == null || !chunk.isUnsaved()
                || chunk.getPersistedStatus().getChunkType() != ChunkType.LEVELCHUNK) {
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
        Map<Long, CompoundTag> cache = existing;
        if (cache == null) {
            cache = new HashMap<>(dirty.size() * 2);
            PRTS_PREBUILT_NBT.set(cache);
            ownedCache.set(true);
        }
        this.prts$parallelEncodeBatch(dirty, cache);
    }

    @Inject(method = "processUnloads", at = @At("RETURN"), require = 1)
    private void prts$clearUnloadPrebuiltNbt(BooleanSupplier hasMoreTime, CallbackInfo ci,
                                             @Share("prts$ownedUnloadCache") LocalBooleanRef ownedCache) {
        if (ownedCache.get()) {
            PRTS_PREBUILT_NBT.remove();
        }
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
        CompoundTag tag = prebuilt == null ? null : prebuilt.remove(chunk.getPos().toLong());
        if (tag == null) {
            tag = original.call(serverLevel, chunk);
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
