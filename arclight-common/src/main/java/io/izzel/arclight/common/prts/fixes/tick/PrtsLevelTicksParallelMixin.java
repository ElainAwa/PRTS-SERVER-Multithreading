/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;

/** Dispatches collected scheduled block and fluid ticks across spatially disjoint chunk islands
 * when parallel execution is enabled, backs off non-entity-ticking border containers in
 * sortContainersToTick, and isolates in-wave schedule/query operations per island. */
@Mixin(LevelTicks.class)
public abstract class PrtsLevelTicksParallelMixin<T> implements TickParallelRuntime.LevelTicksOwnerBridge {

    @Shadow
    @Final
    private LongPredicate tickCheck;

    @Shadow
    @Final
    private Long2ObjectMap<LevelChunkTicks<T>> allContainers;

    @Shadow
    @Final
    private Long2LongMap nextTickForContainer;

    @Shadow
    @Final
    private Queue<LevelChunkTicks<T>> containersToTick;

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

    @Unique
    private static final int PRTS_FLUID_TICKS_PER_TICK_CAP = 4096;

    @ModifyVariable(method = "tick(JILjava/util/function/BiConsumer;)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int prts$smoothFluidTickBurstBudget(int maxTicks) {
        if (this.prts$fluid && KernelSettings.entityParallelFast() && maxTicks > PRTS_FLUID_TICKS_PER_TICK_CAP) {
            return PRTS_FLUID_TICKS_PER_TICK_CAP;
        }
        return maxTicks;
    }

    @Inject(method = "sortContainersToTick(J)V", at = @At("HEAD"), cancellable = true)
    private void prts$backoffInactiveContainers(long gameTime, CallbackInfo ci) {
        if (!KernelSettings.entityParallelFast()) {
            return;
        }
        ObjectIterator<Long2LongMap.Entry> it = Long2LongMaps.fastIterator(this.nextTickForContainer);
        while (it.hasNext()) {
            Long2LongMap.Entry entry = it.next();
            long next = entry.getLongValue();
            if (next > gameTime) {
                continue;
            }
            long chunkPos = entry.getLongKey();
            LevelChunkTicks<T> container = this.allContainers.get(chunkPos);
            if (container == null) {
                it.remove();
                continue;
            }
            ScheduledTick<T> peek = container.peek();
            if (peek == null) {
                it.remove();
                continue;
            }
            long trigger = peek.triggerTick();
            if (trigger > gameTime) {
                entry.setValue(trigger);
            } else if (this.tickCheck.test(chunkPos)) {
                it.remove();
                this.containersToTick.add(container);
            } else {
                // Non-entity-ticking border chunk: recheck in 20 ticks instead of every tick.
                entry.setValue(gameTime + 20L);
            }
        }
        ci.cancel();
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

    @WrapMethod(method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V")
    @SuppressWarnings("unchecked")
    private void prts$deferInWaveSchedule(ScheduledTick<T> tick, Operation<Void> original) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            scope.deferSchedule((LevelTicks<T>) (Object) this, tick);
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            LevelTicks<T> self = (LevelTicks<T>) (Object) this;
            beScope.deferPostAction(() -> self.schedule(tick));
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            LevelTicks<T> self = (LevelTicks<T>) (Object) this;
            modScope.deferWorldSyncAction(() -> self.schedule(tick));
            return;
        }
        original.call(tick);
    }

    @WrapMethod(method = "hasScheduledTick(Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Z")
    @SuppressWarnings("unchecked")
    private boolean prts$checkDeferredSchedule(BlockPos pos, T type, Operation<Boolean> original) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null && scope.hasDeferredSchedule((LevelTicks<T>) (Object) this, pos, type)) {
            return true;
        }
        return original.call(pos, type);
    }

    @WrapMethod(method = "willTickThisTick(Lnet/minecraft/core/BlockPos;Ljava/lang/Object;)Z")
    @SuppressWarnings("unchecked")
    private boolean prts$checkInWaveRemaining(BlockPos pos, T type, Operation<Boolean> original) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            return scope.willTickRemaining((LevelTicks<T>) (Object) this, pos, type);
        }
        return original.call(pos, type);
    }
}
