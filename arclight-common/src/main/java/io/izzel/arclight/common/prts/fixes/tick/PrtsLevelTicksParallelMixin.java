/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.BiConsumer;

/** Dispatches collected scheduled block and fluid ticks across spatially disjoint chunk islands
 * when parallel execution is enabled, and isolates in-wave schedule/query operations per island. */
@Mixin(LevelTicks.class)
public abstract class PrtsLevelTicksParallelMixin<T> implements TickParallelRuntime.LevelTicksOwnerBridge {

    @Shadow
    @Final
    private Queue<ScheduledTick<T>> toRunThisTick;

    @Shadow
    @Final
    private List<ScheduledTick<T>> alreadyRunThisTick;

    @Shadow
    @Final
    private Set<ScheduledTick<?>> toRunThisTickSet;

    @Unique
    private ServerLevel prts$ownerLevel;

    @Unique
    private boolean prts$fluid;

    @Override
    public void prts$bindOwner(ServerLevel level, boolean fluid) {
        this.prts$ownerLevel = level;
        this.prts$fluid = fluid;
    }

    @Inject(method = "runCollectedTicks(Ljava/util/function/BiConsumer;)V",
        at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void prts$runCollectedTicksParallel(BiConsumer<BlockPos, T> ticker, CallbackInfo ci) {
        if (this.prts$ownerLevel == null) {
            return;
        }
        LevelTicks<T> self = (LevelTicks<T>) (Object) this;
        if (TickParallelRuntime.runScheduledTickWave(this.prts$ownerLevel, self, this.prts$fluid,
            this.toRunThisTick, this.alreadyRunThisTick, this.toRunThisTickSet, ticker)) {
            ci.cancel();
        }
    }

    @Inject(method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V",
        at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void prts$deferInWaveSchedule(ScheduledTick<T> tick, CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            scope.deferSchedule((LevelTicks<T>) (Object) this, tick);
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            LevelTicks<T> self = (LevelTicks<T>) (Object) this;
            beScope.deferPostAction(() -> self.schedule(tick));
            ci.cancel();
        }
    }

    @Inject(method = "hasScheduledTick(Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Z",
        at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void prts$checkDeferredSchedule(BlockPos pos, T type, CallbackInfoReturnable<Boolean> cir) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null && scope.hasDeferredSchedule((LevelTicks<T>) (Object) this, pos, type)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "willTickThisTick(Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Z",
        at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void prts$checkInWaveRemaining(BlockPos pos, T type, CallbackInfoReturnable<Boolean> cir) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            cir.setReturnValue(scope.willTickRemaining((LevelTicks<T>) (Object) this, pos, type));
        }
    }
}
