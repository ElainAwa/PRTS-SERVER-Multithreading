/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkCompletionState;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkRequestWiring;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.OffThreadChunkReadContext;
import io.izzel.arclight.common.prts.kernel.domain.chunk.PlayerFlightPredictor;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkGenerationTask;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.util.StaticCache2D;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.ChunkType;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.ChunkStorage;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import com.mojang.datafixers.DataFixer;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Offloads world-generation CPU stages in {@link ChunkMap#applyStep} onto the shared bounded
 * {@link ChunkColdExecutor} when {@code chunk-parallel} is enabled, serializing cross-chunk write
 * scopes through {@link ChunkParallelRuntime} and wiring real {@code ENTITY_TICKING} linkage and
 * unload generation advances. Vanilla single-actor execution stays intact whenever the switch is off
 * or the cold executor is unavailable; recoverable mod-generator concurrency faults quarantine only
 * the offending generator class and retry cleanly once.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkMap.class)
public abstract class PrtsChunkParallelGenerationMixin extends ChunkStorage {

    private PrtsChunkParallelGenerationMixin(RegionStorageInfo info, Path path, DataFixer fixer, boolean sync) {
        super(info, path, fixer, sync);
    }

    @Unique
    private static final Logger PRTS_LOGGER = LoggerFactory.getLogger("PRTS-ChunkParallel");

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    public ServerLevel level;

    @Shadow
    @Final
    private WorldGenContext worldGenContext;

    @Shadow
    @Final
    private ChunkGeneratorStructureState chunkGeneratorState;

    @Shadow
    @Final
    public ChunkProgressListener progressListener;

    @Shadow
    @Final
    public Long2ObjectLinkedOpenHashMap<ChunkHolder> updatingChunkMap;

    @Shadow
    public volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Shadow
    @Final
    @Mutable
    private Long2ByteMap chunkTypeCache;

    @Shadow
    @Final
    private BlockableEventLoop<Runnable> mainThreadExecutor;

    @Shadow
    @Final
    private PoiManager poiManager;

    @Shadow
    private CompletableFuture<Optional<CompoundTag>> readChunk(ChunkPos pos) {
        throw new AssertionError();
    }

    @Shadow
    private ChunkAccess createEmptyChunk(ChunkPos pos) {
        throw new AssertionError();
    }

    @Shadow
    private ChunkAccess handleChunkLoadFailure(Throwable error, ChunkPos pos) {
        throw new AssertionError();
    }

    @Shadow
    private byte markPosition(ChunkPos pos, ChunkType type) {
        throw new AssertionError();
    }

    @Shadow
    public abstract DistanceManager getDistanceManager();

    @Shadow
    private int serverViewDistance;

    @Shadow
    private void runGenerationTask(ChunkGenerationTask task) {
        throw new AssertionError();
    }

    @Shadow
    private static boolean isChunkDataValid(CompoundTag tag) {
        throw new AssertionError();
    }

    @Unique
    private String prts$cachedWorldId;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void prts$wrapChunkTypeCache(CallbackInfo ci) {
        this.chunkTypeCache = Long2ByteMaps.synchronize(this.chunkTypeCache);
        KernelSettings.chunkParallel();
        DistanceManager dm = this.getDistanceManager();
        if ((Object) dm instanceof ChunkParallelRuntime.WorldScopedQueue scoped) {
            scoped.prts$bindWorldId(this.prts$worldId());
        }
    }

    @Inject(method = "scheduleChunkLoad", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$offThreadEmptyChunkLoad(ChunkPos pos, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        CompletableFuture<ChunkAccess> future = this.readChunk(pos)
            .thenCompose(opt -> {
                if (opt.isPresent()) {
                    CompoundTag tag = opt.get();
                    if (isChunkDataValid(tag)) {
                        if (KernelSettings.chunkParallelFast() && !ArclightServer.isPrimaryThread()) {
                            try (OffThreadChunkReadContext.Scope scope = OffThreadChunkReadContext.enter()) {
                                ChunkAccess decoded = ChunkSerializer.read(
                                    this.level, this.poiManager, this.storageInfo(), pos, tag);
                                OffThreadChunkReadContext.DeferredReplay replay = scope.detach();
                                return CompletableFuture.supplyAsync(() -> {
                                    this.level.getProfiler().incrementCounter("chunkLoad");
                                    replay.runAll();
                                    this.markPosition(pos, decoded.getPersistedStatus().getChunkType());
                                    return decoded;
                                }, this.mainThreadExecutor);
                            } catch (Throwable ignored) {
                                // Fall back to main-thread read for third-party serializer hooks.
                            }
                        }
                        return CompletableFuture.supplyAsync(() -> {
                            this.level.getProfiler().incrementCounter("chunkLoad");
                            ChunkAccess chunk = ChunkSerializer.read(
                                this.level, this.poiManager, this.storageInfo(), pos, tag);
                            this.markPosition(pos, chunk.getPersistedStatus().getChunkType());
                            return chunk;
                        }, this.mainThreadExecutor);
                    }
                    LOGGER.error("Chunk file at {} is missing level data, skipping", pos);
                }
                return CompletableFuture.completedFuture(this.createEmptyChunk(pos));
            })
            .exceptionallyAsync(error -> this.handleChunkLoadFailure(error, pos), this.mainThreadExecutor);
        cir.setReturnValue(future);
    }

    @Unique
    private String prts$worldId() {
        String id = this.prts$cachedWorldId;
        if (id == null) {
            id = this.level.dimension().location().toString();
            this.prts$cachedWorldId = id;
        }
        return id;
    }

    @Unique
    private static boolean prts$isParallelGenTarget(ChunkStatus status) {
        return status == ChunkStatus.STRUCTURE_STARTS
            || status == ChunkStatus.STRUCTURE_REFERENCES
            || status == ChunkStatus.BIOMES
            || status == ChunkStatus.NOISE
            || status == ChunkStatus.SURFACE
            || status == ChunkStatus.CARVERS
            || status == ChunkStatus.FEATURES
            || status == ChunkStatus.SPAWN;
    }

    @Unique
    private static int prts$stageBaseScore(ChunkStatus status) {
        // Stage-first completion ordering (SRPT): finish near-FULL chunks before opening new ones
        // so in-flight pyramids drain rapidly to FULL without starving neighbor prerequisites.
        if (status == ChunkStatus.SPAWN) {
            return 1_000_000;
        }
        if (status == ChunkStatus.FEATURES) {
            return 2_000_000;
        }
        if (status == ChunkStatus.CARVERS) {
            return 3_000_000;
        }
        if (status == ChunkStatus.SURFACE) {
            return 4_000_000;
        }
        if (status == ChunkStatus.NOISE) {
            return 5_000_000;
        }
        if (status == ChunkStatus.BIOMES) {
            return 6_000_000;
        }
        if (status == ChunkStatus.STRUCTURE_REFERENCES) {
            return 7_000_000;
        }
        return 8_000_000;
    }

    @Inject(method = "applyStep", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$dispatchParallelStep(
            GenerationChunkHolder holder,
            ChunkStep step,
            StaticCache2D<GenerationChunkHolder> cache,
            CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        ChunkStatus target = step.targetStatus();
        if (!prts$isParallelGenTarget(target)) {
            return;
        }
        WorldGenContext ctx = this.worldGenContext;
        Class<?> generatorClass = ctx.generator() == null ? null : ctx.generator().getClass();
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
        if (executor == null) {
            return;
        }
        ChunkPos pos = holder.getPos();
        GenerationChunkHolder center = cache.get(pos.x, pos.z);
        ChunkAccess parent = center.getChunkIfPresentUnchecked(target.getParent());
        if (parent == null) {
            cir.setReturnValue(CompletableFuture.failedFuture(new IllegalStateException("Parent chunk missing")));
            return;
        }
        if (target == ChunkStatus.STRUCTURE_STARTS) {
            this.chunkGeneratorState.ensureStructuresGenerated();
        }
        int writeRadius = Math.max(0, step.blockStateWriteRadius());
        String worldId = this.prts$worldId();
        PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
        boolean fastFlight = predictor.hasFastFlight(worldId);
        int rawSpatial = fastFlight
            ? predictor.scoreAdmissionForWorld(worldId, pos.x, pos.z)
            : predictor.scoreForWorld(worldId, pos.x, pos.z);
        boolean nearPlayer = holder.getTicketLevel() <= 33;
        int spatialScore = Math.min(999_999, rawSpatial);
        int priorityScore = prts$stageBaseScore(target) + spatialScore;

        CompletableFuture<ChunkAccess> future = ChunkParallelRuntime.instance().dispatchStepWithScore(
            executor,
            worldId,
            pos.x,
            pos.z,
            writeRadius,
            nearPlayer,
            priorityScore,
            generatorClass,
            () -> step.apply(ctx, cache, parent),
            thrown -> PRTS_LOGGER.warn(
                "Quarantined non-thread-safe ChunkGenerator {} in world {} to serialized lane after {} at stage {}",
                generatorClass == null ? "unknown" : generatorClass.getName(), worldId, thrown.toString(), target, thrown));
        if (future == null) {
            return;
        }
        this.progressListener.onStatusChange(pos, target);
        cir.setReturnValue(future);
    }

    @Inject(method = "runGenerationTask", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$dispatchGenerationTaskConcurrent(ChunkGenerationTask task, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast() || KernelSettings.pipelineJobs()) {
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
        if (executor == null) {
            return;
        }
        GenerationChunkHolder center = task.getCenter();
        ChunkPos pos = center.getPos();
        String worldId = this.prts$worldId();
        PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
        boolean fastFlight = predictor.hasFastFlight(worldId);
        int rawScore = fastFlight
            ? predictor.scoreAdmissionForWorld(worldId, pos.x, pos.z)
            : predictor.scoreForWorld(worldId, pos.x, pos.z);
        boolean nearPlayer = center.getTicketLevel() <= 33;
        ChunkColdExecutor.Priority priority = ChunkParallelRuntime.instance().classify(
            worldId, pos.toLong(), nearPlayer);
        int score = Math.min(999_999, rawScore);
        boolean accepted = executor.submit(priority, score, () -> this.prts$advanceGenerationTask(task));
        if (accepted) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "runGenerationTask", require = 1,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkTaskPriorityQueueSorter;message(Lnet/minecraft/server/level/GenerationChunkHolder;Ljava/lang/Runnable;)Lnet/minecraft/server/level/ChunkTaskPriorityQueueSorter$Message;"))
    private ChunkTaskPriorityQueueSorter.Message<Runnable> prts$guardVanillaGenerationTask(
            GenerationChunkHolder center, Runnable body,
            Operation<ChunkTaskPriorityQueueSorter.Message<Runnable>> original,
            @Local(argsOnly = true) ChunkGenerationTask task) {
        // Vanilla uses wait.thenRun without catch, leaving holder.task and pending futures stuck
        // forever on exceptional completion or synchronous step failure.
        return original.call(center, (Runnable) () -> this.prts$advanceGenerationTask(task));
    }

    @Unique
    private void prts$advanceGenerationTask(ChunkGenerationTask task) {
        try {
            CompletableFuture<?> wait = task.runUntilWait();
            while (wait != null && wait.isDone()) {
                if (wait.isCompletedExceptionally()) {
                    task.markForCancellation();
                }
                wait = task.runUntilWait();
            }
            if (wait != null) {
                wait.whenComplete((ignored, error) -> {
                    if (error != null) {
                        task.markForCancellation();
                    }
                    this.runGenerationTask(task);
                });
            }
        } catch (Throwable thrown) {
            PRTS_LOGGER.error("ChunkGenerationTask advancement failed for {} (target={})",
                task.getCenter().getPos(), task.targetStatus, thrown);
            try {
                task.markForCancellation();
                CompletableFuture<?> cleanupWait = task.runUntilWait();
                if (cleanupWait != null) {
                    cleanupWait.whenComplete((ignored, ignoredErr) -> this.runGenerationTask(task));
                }
            } catch (Throwable cleanup) {
                thrown.addSuppressed(cleanup);
            }
            try {
                if ((Object) task.getCenter() instanceof ChunkParallelRuntime.HolderGeneration holderGen) {
                    holderGen.prts$failIncompleteStatus(task.targetStatus);
                }
            } catch (Throwable failErr) {
                thrown.addSuppressed(failErr);
            }
            throw thrown;
        }
    }

    @Inject(method = "move", at = @At("HEAD"), require = 1)
    private void prts$trackPlayerFlightVector(ServerPlayer player, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast() || player == null) {
            return;
        }
        PlayerFlightPredictor.instance().updatePlayer(
            this.prts$worldId(),
            player.getId(),
            player.getX() / 16.0,
            player.getZ() / 16.0,
            this.serverViewDistance,
            this.level.getGameTime());
    }

    @Inject(method = "onFullChunkStatusChange", at = @At("HEAD"), require = 1)
    private void prts$syncEntityTickingLinkage(ChunkPos pos, FullChunkStatus status, CallbackInfo ci) {
        long packed = pos.toLong();
        if (status == FullChunkStatus.INACCESSIBLE) {
            OwnerReadDemand.evictStructureChunk(this.level.getChunkSource(), packed);
        }
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        String worldId = this.prts$worldId();
        long epoch = KernelModule.instance().guard().worldEpochs().epochOf(worldId);
        ChunkHolder holder = this.updatingChunkMap.get(packed);
        if (holder == null) {
            holder = this.visibleChunkMap.get(packed);
        }
        long holderGen = holder == null
            ? 0L
            : ((ChunkParallelRuntime.HolderGeneration) (Object) holder).prts$holderGen();
        if (status.isOrAfter(FullChunkStatus.ENTITY_TICKING)) {
            ChunkCompletionState completion = ChunkRequestWiring.completion(worldId, packed);
            ChunkParallelRuntime.instance().onEntityTicking(worldId, epoch, holderGen, packed, completion);
        } else if (status == FullChunkStatus.INACCESSIBLE) {
            ChunkParallelRuntime.instance().onChunkUnloading(worldId, epoch, holderGen + 1L, packed);
        }
    }

    @Inject(method = "scheduleUnload", at = @At("HEAD"), require = 1)
    private void prts$advanceHolderOnUnload(long chunkPos, ChunkHolder holder, CallbackInfo ci) {
        OwnerReadDemand.evictStructureChunk(this.level.getChunkSource(), chunkPos);
        long newGen = ((ChunkParallelRuntime.HolderGeneration) (Object) holder).prts$advanceHolderGen();
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        String worldId = this.prts$worldId();
        long epoch = KernelModule.instance().guard().worldEpochs().epochOf(worldId);
        ChunkParallelRuntime.instance().onChunkUnloading(worldId, epoch, newGen, chunkPos);
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void prts$cleanupWorldRuntimeOnClose(CallbackInfo ci) {
        String worldId = this.prts$worldId();
        ChunkParallelRuntime.instance().unloadWorld(worldId);
        PlayerFlightPredictor.instance().unloadWorld(worldId);
    }
}
