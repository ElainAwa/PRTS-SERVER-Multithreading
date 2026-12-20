/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightParallelRuntime;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.util.thread.ProcessorMailbox;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LightChunkGetter;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Replaces per-block lambda allocations in {@link ThreadedLevelLightEngine#checkBlock} with
 * deduplicated packed-coordinate batching and wires {@link LightParallelRuntime} convergence
 * tracking, storm-slice backpressure, and unload stale-solve rejection into {@code runUpdate}.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ThreadedLevelLightEngine.class)
public abstract class PrtsThreadedLightEngineMixin extends LevelLightEngine {

    protected PrtsThreadedLightEngineMixin(LightChunkGetter chunkSource, boolean blockLight, boolean skyLight) {
        super(chunkSource, blockLight, skyLight);
    }

    @Shadow
    @Final
    private ChunkMap chunkMap;

    @Shadow
    @Final
    private ProcessorMailbox<Runnable> taskMailbox;

    @Shadow
    @Final
    private ObjectList<?> lightTasks;

    @Shadow
    @Final
    private AtomicBoolean scheduled;

    @Shadow
    public abstract void tryScheduleUpdate();

    @Shadow
    protected abstract void runUpdate();

    @Unique
    private String prts$worldId;

    @Unique
    private final BlockPos.MutableBlockPos prts$drainCursor = new BlockPos.MutableBlockPos();

    @Unique
    private LightParallelRuntime.DrainBatch prts$activeBatch;

    @Unique
    private String prts$worldId() {
        String id = this.prts$worldId;
        if (id == null) {
            id = this.chunkMap.level.dimension().location().toString();
            this.prts$worldId = id;
        }
        return id;
    }

    @Inject(method = "checkBlock", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$enqueuePackedBlockUpdate(BlockPos pos, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        String worldId = this.prts$worldId();
        long epoch = KernelModule.instance().guard().worldEpochs().epochOf(worldId);
        long chunkPos = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        ChunkHolder holder = this.chunkMap.visibleChunkMap.get(chunkPos);
        long holderGen = holder == null
            ? 0L
            : ((ChunkParallelRuntime.HolderGeneration) (Object) holder).prts$holderGen();
        LightParallelRuntime.instance().enqueueDirtyBlock(
            worldId, epoch, holderGen, pos.getX(), pos.getY(), pos.getZ(), pos.asLong());
        this.tryScheduleUpdate();
        ci.cancel();
    }

    @Inject(method = "tryScheduleUpdate", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$scheduleForPackedDirtyBlocks(CallbackInfo ci) {
        boolean hasPackedDirty = KernelSettings.chunkParallelFast()
            && LightParallelRuntime.instance().hasPendingDirty(this.prts$worldId());
        if (!hasPackedDirty && this.lightTasks.isEmpty() && !super.hasLightWork()) {
            ci.cancel();
            return;
        }
        if (this.scheduled.compareAndSet(false, true)) {
            this.taskMailbox.tell(() -> {
                boolean succeeded = false;
                try {
                    this.runUpdate();
                    succeeded = true;
                } finally {
                    this.prts$activeBatch = null;
                    this.scheduled.set(false);
                }
                if (succeeded) {
                    this.tryScheduleUpdate();
                }
            });
        }
        ci.cancel();
    }

    @Inject(method = "runUpdate",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I"),
        require = 1)
    private void prts$drainPackedDirtyBlocksBeforeSolve(CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        LightParallelRuntime.DrainBatch batch = LightParallelRuntime.instance()
            .drainBatch(this.prts$worldId(), LightParallelRuntime.MAX_BLOCKS_PER_DRAIN);
        this.prts$activeBatch = batch;
        if (batch == null) {
            return;
        }
        BlockPos.MutableBlockPos cursor = this.prts$drainCursor;
        for (long packed : batch.blockPositions()) {
            cursor.set(packed);
            super.checkBlock(cursor);
        }
    }

    @Inject(method = "runUpdate",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;runLightUpdates()I",
            shift = At.Shift.AFTER),
        require = 1)
    private void prts$finishConvergenceAfterSolve(CallbackInfo ci) {
        LightParallelRuntime.DrainBatch batch = this.prts$activeBatch;
        this.prts$activeBatch = null;
        if (batch == null) {
            return;
        }
        if (LightParallelRuntime.instance().finishBatch(this.prts$worldId(), batch)) {
            this.tryScheduleUpdate();
        }
    }

    @Inject(method = "updateChunkStatus", at = @At("HEAD"), require = 1)
    private void prts$rejectStaleLightOnUnload(ChunkPos pos, CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast()) {
            return;
        }
        long packed = pos.toLong();
        if (this.chunkMap.visibleChunkMap.get(packed) == null) {
            LightParallelRuntime.instance().onChunkUnload(this.prts$worldId(), packed);
        }
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void prts$cleanupLightRuntimeOnClose(CallbackInfo ci) {
        LightParallelRuntime.instance().unloadWorld(this.prts$worldId());
    }
}
