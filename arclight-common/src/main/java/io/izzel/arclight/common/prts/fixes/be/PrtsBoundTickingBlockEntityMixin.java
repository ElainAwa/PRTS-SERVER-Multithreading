/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.CrashReport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import javax.annotation.Nullable;

/** Exposes the backing BlockEntity of LevelChunk$BoundTickingBlockEntity for O(1) parallel
 * admission, accelerates repeated chunk/state validation via cached section references, and lets
 * controlled worker control-flow signals bypass CrashReport construction. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class PrtsBoundTickingBlockEntityMixin implements BlockEntityParallelRuntime.TickerBridge {

    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Unique
    private LevelChunkSection prts$cachedSection;

    @Unique
    private BlockPos prts$cachedBoundPosRef;

    @Unique
    private boolean prts$inBoundChunk;

    @Unique
    private BlockPos prts$cachedSectionPosRef;

    @Unique
    private int prts$cachedLocalCoords = -1;

    @Unique
    private long prts$cachedBlockPos = Long.MIN_VALUE;

    @Unique
    private BlockState prts$lastValidState;

    @Unique
    private boolean prts$fastStateHit;

    @Unique
    private volatile long prts$lastExecutedSeq = Long.MIN_VALUE;

    @Unique
    private long prts$liveCompatSeq = Long.MIN_VALUE;

    @Unique
    private long prts$cachedWaveId;

    @Unique
    private Object prts$cachedResolvedEntry;

    @Override
    @Nullable
    public BlockEntity prts$blockEntity() {
        return this.blockEntity;
    }

    @Override
    public long prts$lastExecutedSeq() {
        return this.prts$lastExecutedSeq;
    }

    @Override
    public void prts$setLastExecutedSeq(long seq) {
        this.prts$lastExecutedSeq = seq;
    }

    @Override
    public long prts$liveCompatSeq() {
        return this.prts$liveCompatSeq;
    }

    @Override
    public void prts$setLiveCompatSeq(long seq) {
        this.prts$liveCompatSeq = seq;
    }

    @Override
    public long prts$cachedWaveId() {
        return this.prts$cachedWaveId;
    }

    @Override
    @Nullable
    public Object prts$cachedResolvedEntry() {
        return this.prts$cachedResolvedEntry;
    }

    @Override
    public void prts$setCachedWave(long waveId, @Nullable Object resolvedEntry) {
        this.prts$cachedWaveId = waveId;
        this.prts$cachedResolvedEntry = resolvedEntry;
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/LevelChunk;isTicking(Lnet/minecraft/core/BlockPos;)Z"))
    private boolean prts$fastChunkTicking(LevelChunk chunk, BlockPos pos, Operation<Boolean> original) {
        if (!KernelSettings.entityOrChunkParallelFast() && !KernelSettings.modParallelFast()) {
            return original.call(chunk, pos);
        }
        if (chunk instanceof BlockEntityParallelRuntime.ChunkTickingCache cache) {
            long knownGameTime = -1L;
            ModWaveScope modScope = ModWaveScope.current();
            if (modScope != null) {
                knownGameTime = modScope.gameTime();
            } else {
                BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
                if (beScope != null) {
                    knownGameTime = beScope.gameTime();
                }
            }
            if (pos == this.prts$cachedBoundPosRef && this.prts$inBoundChunk) {
                return cache.prts$isBoundBlockTickingFast(pos, knownGameTime);
            }
            ChunkPos cp = chunk.getPos();
            if ((pos.getX() >> 4) == cp.x && (pos.getZ() >> 4) == cp.z) {
                if (!(pos instanceof BlockPos.MutableBlockPos)) {
                    this.prts$cachedBoundPosRef = pos;
                    this.prts$inBoundChunk = true;
                }
                return cache.prts$isBoundBlockTickingFast(pos, knownGameTime);
            }
            this.prts$cachedBoundPosRef = null;
            this.prts$inBoundChunk = false;
            return cache.prts$isBlockTickingFast(pos);
        }
        return original.call(chunk, pos);
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/chunk/LevelChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState prts$fastGetBlockState(LevelChunk chunk, BlockPos pos, Operation<BlockState> original) {
        if (!KernelSettings.entityOrChunkParallelFast() && !KernelSettings.modParallelFast()) {
            this.prts$fastStateHit = false;
            return original.call(chunk, pos);
        }
        LevelChunkSection section = this.prts$cachedSection;
        BlockState lastValid = this.prts$lastValidState;
        if (section != null && lastValid != null) {
            if (pos == this.prts$cachedSectionPosRef || pos.asLong() == this.prts$cachedBlockPos) {
                int packed = this.prts$cachedLocalCoords;
                BlockState current = section.getBlockState(packed & 15, (packed >>> 8) & 15, (packed >>> 4) & 15);
                if (current == lastValid) {
                    this.prts$fastStateHit = true;
                    return current;
                }
            }
        }
        this.prts$fastStateHit = false;
        BlockState actual = original.call(chunk, pos);
        this.prts$bindSectionCache(chunk, pos, pos.asLong());
        return actual;
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/BlockEntityType;isValid(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean prts$fastIsValidBlockState(BlockEntityType<?> type, BlockState state,
                                               Operation<Boolean> original) {
        if (this.prts$fastStateHit && state == this.prts$lastValidState) {
            return true;
        }
        boolean valid = original.call(type, state);
        this.prts$lastValidState = valid ? state : null;
        return valid;
    }

    @Unique
    private void prts$bindSectionCache(LevelChunk chunk, BlockPos pos, long posLong) {
        if (chunk.getLevel().isDebug()) {
            this.prts$cachedSection = null;
            this.prts$cachedSectionPosRef = null;
            this.prts$cachedBlockPos = Long.MIN_VALUE;
            return;
        }
        ChunkPos cp = chunk.getPos();
        if ((pos.getX() >> 4) != cp.x || (pos.getZ() >> 4) != cp.z) {
            this.prts$cachedSection = null;
            this.prts$cachedSectionPosRef = null;
            this.prts$cachedBlockPos = Long.MIN_VALUE;
            return;
        }
        int sectionIdx = chunk.getSectionIndex(pos.getY());
        LevelChunkSection[] sections = chunk.getSections();
        if (sectionIdx >= 0 && sectionIdx < sections.length && sections[sectionIdx] != null) {
            this.prts$cachedSection = sections[sectionIdx];
            this.prts$cachedSectionPosRef = pos instanceof BlockPos.MutableBlockPos ? null : pos;
            this.prts$cachedLocalCoords = ((pos.getY() & 15) << 8) | ((pos.getZ() & 15) << 4) | (pos.getX() & 15);
            this.prts$cachedBlockPos = posLong;
        } else {
            this.prts$cachedSection = null;
            this.prts$cachedSectionPosRef = null;
            this.prts$cachedBlockPos = Long.MIN_VALUE;
        }
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/CrashReport;forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;"))
    private CrashReport prts$bypassCrashReportForWorkerSignals(Throwable thrown, String title,
                                                               Operation<CrashReport> original) {
        if (ModWaveScope.active()
            || BlockEntityParallelRuntime.active()
            || Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread) {
            ModWaveScope.CrossIslandWriteException cross = ModWaveScope.unwrapCrossIslandWrite(thrown);
            if (cross != null) {
                throw cross;
            }
            OwnerReadDemand.ColdChunkPendingSignal cold = OwnerReadDemand.unwrapColdChunkPending(thrown);
            if (cold != null) {
                throw cold;
            }
        }
        return original.call(thrown, title);
    }
}
