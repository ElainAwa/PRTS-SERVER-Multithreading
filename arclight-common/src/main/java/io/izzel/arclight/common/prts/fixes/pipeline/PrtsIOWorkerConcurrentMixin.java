/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.PlayerFlightPredictor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.RegionSingleWriter;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveWatermarkLedger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.io.IOException;
import java.util.BitSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Parallelizes disk chunk reads and multi-region chunk writes in {@link IOWorker} over the shared
 * {@link ChunkColdExecutor}. Distinct region files read, compress, and write concurrently while
 * writes to the same region file stay strictly serialized via per-region locks and
 * {@link RegionSingleWriter}; {@link IOWorker#synchronize} and {@link IOWorker#close} await all
 * in-flight async writes before flushing or closing storage.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(IOWorker.class)
public abstract class PrtsIOWorkerConcurrentMixin {

    @Unique
    private static final Logger PRTS_IO_LOGGER = LoggerFactory.getLogger("PRTS-ChunkIO");

    @Unique
    private record PendingOverlay(long gen, @Nullable CompoundTag data, boolean oldChunk) {
        Optional<CompoundTag> toOptionalCopy() {
            return Optional.ofNullable(this.data == null ? null : this.data.copy());
        }
    }

    @Shadow
    @Final
    private AtomicBoolean shutdownRequested;

    @Shadow
    @Final
    private RegionFileStorage storage;

    @Shadow
    private boolean isOldChunk(CompoundTag tag) {
        throw new AssertionError();
    }

    @Unique
    private String prts$cachedWorldId;

    @Unique
    private String prts$worldId() {
        String id = this.prts$cachedWorldId;
        if (id == null) {
            var dim = this.storage.info().dimension();
            id = dim == null ? "" : dim.location().toString();
            this.prts$cachedWorldId = id;
        }
        return id;
    }

    @Unique
    private final ConcurrentHashMap<ChunkPos, PendingOverlay> prts$pendingOverlay = new ConcurrentHashMap<>();

    @Unique
    private final AtomicInteger prts$oldOverlayCount = new AtomicInteger();

    @Unique
    private final ConcurrentHashMap<Long, SaveParallelRuntime.RegionWriteLane> prts$regionLanes =
        new ConcurrentHashMap<>();

    @Unique
    private final Set<CompletableFuture<Void>> prts$inFlightWrites = ConcurrentHashMap.newKeySet();

    @Unique
    private final AtomicLong prts$writeGen = new AtomicLong();

    @Unique
    private final ThreadLocal<Long> prts$activeStoreGen = new ThreadLocal<>();

    @Unique
    private volatile String prts$cachedStorageKey;

    @Unique
    private String prts$storageKey() {
        String key = this.prts$cachedStorageKey;
        if (key == null) {
            synchronized (this) {
                key = this.prts$cachedStorageKey;
                if (key == null) {
                    var info = this.storage.info();
                    String dim = info.dimension() == null ? "unknown" : info.dimension().location().toString();
                    key = SaveParallelRuntime.nextStorageKey(info.level(), dim, info.type());
                    this.prts$cachedStorageKey = key;
                }
            }
        }
        return key;
    }

    @Unique
    private void prts$pumpRegionLane(SaveParallelRuntime.RegionWriteLane lane, ChunkColdExecutor executor) {
        if (!lane.tryAcquire()) {
            return;
        }
        Runnable runner = () -> {
            try {
                // Drain a small burst per region so higher-priority reads/gen preempt cleanly between bursts.
                for (int i = 0; i < 4; i++) {
                    Runnable step = lane.poll();
                    if (step == null) {
                        break;
                    }
                    step.run();
                }
            } finally {
                lane.release();
                if (!lane.isEmpty()) {
                    prts$pumpRegionLane(lane, executor);
                }
            }
        };
        if (!executor.submit(ChunkColdExecutor.Priority.BACKGROUND, runner)) {
            // Executor unavailable/shutting down: drain inline so synchronize()/close() never stall.
            try {
                Runnable step;
                while ((step = lane.poll()) != null) {
                    step.run();
                }
            } finally {
                lane.release();
            }
        }
    }

    @Unique
    private void prts$putPendingOverlay(ChunkPos pos, long gen, @Nullable CompoundTag data) {
        boolean old = data != null && this.isOldChunk(data);
        if (old) {
            this.prts$oldOverlayCount.incrementAndGet();
        }
        PendingOverlay prev = this.prts$pendingOverlay.put(pos, new PendingOverlay(gen, data, old));
        if (prev != null && prev.oldChunk()) {
            this.prts$oldOverlayCount.decrementAndGet();
        }
    }

    @Unique
    private void prts$removePendingOverlayIfGen(ChunkPos pos, long gen) {
        this.prts$pendingOverlay.computeIfPresent(pos, (k, v) -> {
            if (v.gen() != gen) {
                return v;
            }
            if (v.oldChunk()) {
                this.prts$oldOverlayCount.decrementAndGet();
            }
            return null;
        });
    }

    @Inject(method = "store", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$storeAcrossRegions(ChunkPos pos, @Nullable CompoundTag data,
                                         CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        long gen = this.prts$writeGen.incrementAndGet();
        // ChunkSerializer.write already produces an unshared CompoundTag; copy only if loadAsync hits overlay.
        this.prts$putPendingOverlay(pos, gen, data);
        if (!KernelSettings.chunkParallel() || this.shutdownRequested.get()) {
            this.prts$activeStoreGen.set(gen);
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkIoExecutor();
        if (executor == null) {
            this.prts$activeStoreGen.set(gen);
            return;
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        this.prts$inFlightWrites.add(future);
        long regionCoord = ChunkPos.asLong(pos.getRegionX(), pos.getRegionZ());
        SaveParallelRuntime.RegionWriteLane lane = this.prts$regionLanes.computeIfAbsent(
            regionCoord, ignored -> new SaveParallelRuntime.RegionWriteLane());
        String storageKey = this.prts$storageKey();
        String chunkWriterKey = pos.getRegionX() + "." + pos.getRegionZ() + ":" + pos.x + "," + pos.z;

        lane.enqueue(() -> {
            try {
                RegionSingleWriter.Result result = SaveParallelRuntime.instance().writeRegion(
                    storageKey, chunkWriterKey, gen,
                    () -> ((SaveParallelRuntime.RegionWriter) (Object) this.storage)
                        .prts$writeConcurrent(pos, data));
                if (result.outcome() == RegionSingleWriter.Outcome.FAILED) {
                    future.completeExceptionally(new IOException("Region write failed: " + result.failure()));
                } else {
                    if (result.outcome() == RegionSingleWriter.Outcome.WRITTEN) {
                        SaveWatermarkLedger.noteGlobalProgress();
                    }
                    future.complete(null);
                }
            } catch (Throwable ex) {
                PRTS_IO_LOGGER.error("Failed to store chunk {} concurrently", pos, ex);
                future.completeExceptionally(ex);
            } finally {
                this.prts$inFlightWrites.remove(future);
                this.prts$removePendingOverlayIfGen(pos, gen);
            }
        });
        prts$pumpRegionLane(lane, executor);
        cir.setReturnValue(future);
    }

    @Inject(method = "store", at = @At("RETURN"), require = 1)
    private void prts$clearPendingOverlayOnComplete(ChunkPos pos, @Nullable CompoundTag data,
                                                    CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        Long boxed = this.prts$activeStoreGen.get();
        this.prts$activeStoreGen.remove();
        if (boxed == null) {
            return;
        }
        long gen = boxed;
        CompletableFuture<Void> future = cir.getReturnValue();
        if (future == null) {
            this.prts$removePendingOverlayIfGen(pos, gen);
            return;
        }
        future.whenComplete((ignored, error) -> this.prts$removePendingOverlayIfGen(pos, gen));
    }

    @Inject(method = "loadAsync", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$loadAcrossRegions(ChunkPos pos,
                                        CallbackInfoReturnable<CompletableFuture<Optional<CompoundTag>>> cir) {
        if (!KernelSettings.chunkParallel() || this.shutdownRequested.get()) {
            return;
        }
        PendingOverlay overlay = this.prts$pendingOverlay.get(pos);
        if (overlay != null) {
            cir.setReturnValue(CompletableFuture.completedFuture(overlay.toOptionalCopy()));
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkIoExecutor();
        if (executor == null) {
            return;
        }
        CompletableFuture<Optional<CompoundTag>> result = new CompletableFuture<>();
        long startedNs = System.nanoTime();
        int score = PlayerFlightPredictor.instance().scoreForWorld(this.prts$worldId(), pos.x, pos.z);
        boolean accepted = executor.submit(ChunkColdExecutor.Priority.URGENT, score, () -> {
            try {
                PendingOverlay recheck = this.prts$pendingOverlay.get(pos);
                if (recheck != null) {
                    result.complete(recheck.toOptionalCopy());
                    return;
                }
                CompoundTag tag = (CompoundTag) ((ChunkParallelRuntime.RegionReader) (Object) this.storage)
                    .prts$readConcurrent(pos);
                ChunkParallelRuntime.instance().recordConcurrentIoRead(System.nanoTime() - startedNs);
                result.complete(Optional.ofNullable(tag));
            } catch (Throwable ex) {
                PRTS_IO_LOGGER.warn("Failed to read chunk {} concurrently", pos, ex);
                result.completeExceptionally(ex);
            }
        });
        if (accepted) {
            cir.setReturnValue(result);
        }
    }

    @Inject(method = "createOldDataForRegion", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$createOldDataForRegionFast(int regionX, int regionZ,
                                                 CallbackInfoReturnable<CompletableFuture<BitSet>> cir) {
        if (!KernelSettings.chunkParallelFast() || this.shutdownRequested.get()) {
            return;
        }
        ChunkParallelRuntime.RegionScanner scanner = (ChunkParallelRuntime.RegionScanner) (Object) this.storage;
        boolean anyOldOverlay = this.prts$oldOverlayCount.get() > 0;
        if (!anyOldOverlay
            && (scanner.prts$isKnownModernRegion(regionX, regionZ)
                || !scanner.prts$regionExistsFast(regionX, regionZ))) {
            cir.setReturnValue(CompletableFuture.completedFuture(new BitSet()));
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkIoExecutor();
        if (executor == null) {
            return;
        }
        CompletableFuture<BitSet> result = new CompletableFuture<>();
        int centerX = (regionX << 5) + 16;
        int centerZ = (regionZ << 5) + 16;
        int score = PlayerFlightPredictor.instance().scoreForWorld(this.prts$worldId(), centerX, centerZ);
        boolean accepted = executor.submit(ChunkColdExecutor.Priority.URGENT, score, () -> {
            try {
                BitSet bitSet = scanner.prts$scanOldChunksInRegion(
                    regionX, regionZ, tag -> this.isOldChunk((CompoundTag) tag));
                if (!this.prts$pendingOverlay.isEmpty()) {
                    for (var entry : this.prts$pendingOverlay.entrySet()) {
                        ChunkPos p = entry.getKey();
                        if (p.getRegionX() == regionX && p.getRegionZ() == regionZ) {
                            CompoundTag tag = entry.getValue().data();
                            int bitIndex = p.getRegionLocalZ() * 32 + p.getRegionLocalX();
                            if (tag != null && this.isOldChunk(tag)) {
                                bitSet.set(bitIndex);
                            } else {
                                bitSet.clear(bitIndex);
                            }
                        }
                    }
                }
                result.complete(bitSet);
            } catch (Throwable ex) {
                PRTS_IO_LOGGER.warn("Failed to scan region ({}, {}) concurrently for blending", regionX, regionZ, ex);
                result.complete(new BitSet());
            }
        });
        if (accepted) {
            cir.setReturnValue(result);
        }
    }

    @WrapMethod(method = "synchronize")
    private CompletableFuture<Void> prts$awaitConcurrentWritesBeforeSync(
            boolean flushStorage, Operation<CompletableFuture<Void>> original) {
        CompletableFuture<?>[] pending = this.prts$inFlightWrites.toArray(new CompletableFuture[0]);
        if (pending.length == 0) {
            return original.call(flushStorage);
        }
        return CompletableFuture.allOf(pending)
            .handle((ignored, error) -> null)
            .thenCompose(ignored -> original.call(flushStorage));
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void prts$drainConcurrentWritesBeforeClose(CallbackInfo ci) {
        CompletableFuture<?>[] pending = this.prts$inFlightWrites.toArray(new CompletableFuture[0]);
        if (pending.length > 0) {
            CompletableFuture.allOf(pending).handle((ignored, error) -> null).join();
        }
        if (this.prts$cachedStorageKey != null) {
            SaveParallelRuntime.instance().unloadWorld(this.prts$cachedStorageKey);
        }
    }
}
