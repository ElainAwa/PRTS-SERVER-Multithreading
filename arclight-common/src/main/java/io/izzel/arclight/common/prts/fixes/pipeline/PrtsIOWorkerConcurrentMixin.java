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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private record PendingOverlay(long gen, @Nullable CompoundTag data) {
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

    @Unique
    private final ConcurrentHashMap<ChunkPos, PendingOverlay> prts$pendingOverlay = new ConcurrentHashMap<>();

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
    private String prts$storageKey() {
        return this.storage.info().level() + ":" + this.storage.info().type();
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

    @Inject(method = "store", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$storeAcrossRegions(ChunkPos pos, @Nullable CompoundTag data,
                                         CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        long gen = this.prts$writeGen.incrementAndGet();
        // ChunkSerializer.write already produces an unshared CompoundTag; copy only if loadAsync hits overlay.
        this.prts$pendingOverlay.put(pos, new PendingOverlay(gen, data));
        if (!KernelSettings.chunkParallel() || this.shutdownRequested.get()) {
            this.prts$activeStoreGen.set(gen);
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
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
                this.prts$pendingOverlay.computeIfPresent(pos, (k, v) -> v.gen() == gen ? null : v);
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
            this.prts$pendingOverlay.computeIfPresent(pos, (k, v) -> v.gen() == gen ? null : v);
            return;
        }
        future.whenComplete((ignored, error) ->
            this.prts$pendingOverlay.computeIfPresent(pos, (k, v) -> v.gen() == gen ? null : v));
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
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
        if (executor == null) {
            return;
        }
        CompletableFuture<Optional<CompoundTag>> result = new CompletableFuture<>();
        long startedNs = System.nanoTime();
        boolean accepted = executor.submit(ChunkColdExecutor.Priority.URGENT, () -> {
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
            } catch (Exception ex) {
                PRTS_IO_LOGGER.warn("Failed to read chunk {} concurrently", pos, ex);
                result.completeExceptionally(ex);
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
    }
}
