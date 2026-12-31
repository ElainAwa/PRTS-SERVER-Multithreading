/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Runs world-local scheduled-tick and chunk-source phases concurrently across active ServerLevels
 * and skips duplicate execution when the sequential ServerLevel.tick body visits the same tick. */
@Mixin(ServerLevel.class)
public abstract class PrtsMultiWorldServerLevelMixin implements MultiWorldTickRuntime.WorldTickBridge {

    @Shadow
    @Final
    private LevelTicks<Block> blockTicks;

    @Shadow
    @Final
    private LevelTicks<Fluid> fluidTicks;

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Shadow
    @Final
    private boolean tickTime;

    @Shadow
    @Final
    EntityTickList entityTickList;

    @Shadow
    @Final
    private ObjectLinkedOpenHashSet<BlockEventData> blockEvents;

    @Shadow
    protected abstract void tickTime();

    @Shadow
    private boolean shouldDiscardEntity(Entity entity) {
        throw new AssertionError();
    }

    @Shadow
    private void tickBlock(BlockPos pos, Block block) {
        throw new AssertionError();
    }

    @Shadow
    private void tickFluid(BlockPos pos, Fluid fluid) {
        throw new AssertionError();
    }

    @Unique
    private final long prts$worldIncarnation = MultiWorldTickRuntime.nextWorldIncarnation();

    @Unique
    private int prts$clockTickedAt = Integer.MIN_VALUE;

    @Unique
    private int prts$worldCoreDoneAt = Integer.MIN_VALUE;

    @Unique
    private int prts$activationDoneAt = Integer.MIN_VALUE;

    @Override
    public long prts$worldIncarnation() {
        return this.prts$worldIncarnation;
    }

    @Override
    public boolean prts$activationAlreadyDone(int serverTick) {
        return this.prts$activationDoneAt == serverTick;
    }

    @Override
    public void prts$advanceClockIfOwner(int serverTick) {
        if (this.tickTime) {
            this.tickTime();
            this.prts$clockTickedAt = serverTick;
        }
    }

    @Override
    public void prts$runParallelWorldCore(BooleanSupplier hasTimeLeft, int serverTick, int activeWorldCount) {
        ServerLevel self = (ServerLevel) (Object) this;
        if ((Object) this.blockTicks instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.LevelTicksOwnerBridge b) {
            b.prts$bindOwner(self, false);
        }
        if ((Object) this.fluidTicks instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.LevelTicksOwnerBridge f) {
            f.prts$bindOwner(self, true);
        }
        boolean runActivation = io.izzel.arclight.i18n.ArclightConfig.spec()
            .getOptimization().useActivationAndTrackingRange();
        if (self.tickRateManager().runsNormally() && !self.isDebug()) {
            long gameTime = self.getGameTime();
            long schedStart = PrtsPerfSampler.beginSample();
            this.blockTicks.tick(gameTime, 65536, this::tickBlock);
            this.fluidTicks.tick(gameTime, 65536, this::tickFluid);
            if (schedStart != 0L) {
                PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.SCHEDULED_TICK, System.nanoTime() - schedStart);
            }
        }
        if (io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityParallel()
            && (Object) this.chunkSource instanceof MultiWorldTickRuntime.ChunkCacheThreadBridge ccb) {
            ccb.prts$setDeferChunkMapTick(true);
        }
        long chunkStart = PrtsPerfSampler.beginSample();
        this.chunkSource.tick(hasTimeLeft, true);
        if (chunkStart != 0L) {
            PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.CHUNK_TICK, System.nanoTime() - chunkStart);
        }
        // Run ActivationRange strictly after chunk unloading and natural spawning settle so
        // EntitySectionStorage is read-stable; ActivationRangeMixin parallelizes across players.
        if (runActivation) {
            org.spigotmc.ActivationRange.activateEntities(self);
            this.prts$activationDoneAt = serverTick;
        }
        this.prts$worldCoreDoneAt = serverTick;
    }

    @Override
    public void prts$runParallelEntitiesOffHost(int serverTick) {
        if (!this.blockEvents.isEmpty()
            || !io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture.armed()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
            .prepareOffHostWave(self, this.entityTickList, this::shouldDiscardEntity, serverTick);
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void prts$awaitMultiWorldCoreBeforeTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        MultiWorldTickRuntime.awaitWorldIfActive((ServerLevel) (Object) this);
        if (io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityParallel()
            && (Object) this.chunkSource instanceof MultiWorldTickRuntime.ChunkCacheThreadBridge ccb) {
            ccb.prts$setDeferChunkMapTick(true);
        }
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V",
            shift = At.Shift.AFTER))
    private void prts$runDeferredChunkMapTickAfterCommit(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        if ((Object) this.chunkSource instanceof MultiWorldTickRuntime.ChunkCacheThreadBridge ccb) {
            ccb.prts$flushDeferredChunkMapTick();
        }
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("RETURN"))
    private void prts$ensureDeferredChunkMapTickFlushed(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        if ((Object) this.chunkSource instanceof MultiWorldTickRuntime.ChunkCacheThreadBridge ccb) {
            ccb.prts$flushDeferredChunkMapTick();
        }
    }

    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;tickTime()V"))
    private void prts$skipAlreadyAdvancedClock(ServerLevel instance, Operation<Void> original) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$clockTickedAt == self.getServer().getTickCount()) {
            return;
        }
        original.call(instance);
    }

    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"))
    private <T> void prts$skipAlreadyTickedLevelTicks(LevelTicks<T> queue, long gameTime,
                                                      int maxTicks, BiConsumer<BlockPos, T> ticker,
                                                      Operation<Void> original) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$worldCoreDoneAt == self.getServer().getTickCount()) {
            return;
        }
        long schedStart = PrtsPerfSampler.beginSample();
        original.call(queue, gameTime, maxTicks, ticker);
        if (schedStart != 0L) {
            PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.SCHEDULED_TICK, System.nanoTime() - schedStart);
        }
    }

    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"))
    private void prts$skipAlreadyTickedChunkSource(ServerChunkCache source,
                                                   BooleanSupplier hasTimeLeft, boolean tickChunks,
                                                   Operation<Void> original) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$worldCoreDoneAt == self.getServer().getTickCount()) {
            return;
        }
        long chunkStart = PrtsPerfSampler.beginSample();
        original.call(source, hasTimeLeft, tickChunks);
        if (chunkStart != 0L) {
            PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.CHUNK_TICK, System.nanoTime() - chunkStart);
        }
    }
}
