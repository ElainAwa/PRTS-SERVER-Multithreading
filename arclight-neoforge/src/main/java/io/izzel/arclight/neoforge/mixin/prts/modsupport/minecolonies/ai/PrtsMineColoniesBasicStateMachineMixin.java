/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsStateMachineSkipper;
import net.minecraft.network.chat.Component;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import java.util.function.Consumer;

import static java.time.temporal.ChronoField.HOUR_OF_DAY;
import static java.time.temporal.ChronoField.MINUTE_OF_HOUR;
import static java.time.temporal.ChronoField.SECOND_OF_MINUTE;

/** Shares one static DateTimeFormatter across all BasicStateMachine instances, avoids allocating
 * per-machine history arrays in production until enabled, preserves disabled history on exceptions,
 * and notifies skip-aware subclasses before any transition-table or state mutation. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.entity.ai.statemachine.basestatemachine.BasicStateMachine", remap = false)
public abstract class PrtsMineColoniesBasicStateMachineMixin implements PrtsStateMachineSkipper.BasicStateMachineBridge {

    @Unique
    private static final DateTimeFormatter PRTS_SIMPLE_TIME = new DateTimeFormatterBuilder()
        .appendValue(HOUR_OF_DAY, 2)
        .appendLiteral(':')
        .appendValue(MINUTE_OF_HOUR, 2)
        .appendLiteral(':')
        .appendValue(SECOND_OF_MINUTE, 2)
        .toFormatter();

    @Unique
    private static final Component[] PRTS_EMPTY_HISTORY = new Component[0];

    @Shadow(remap = false)
    protected List<Object> currentStateTransitions;

    @Shadow(remap = false)
    private boolean historyEnabled;

    @Shadow(remap = false)
    private Component[] stateHistory;

    @Final
    @Shadow(remap = false)
    private Consumer<RuntimeException> exceptionHandler;

    @Override
    public List<?> prts$currentStateTransitions() {
        return this.currentStateTransitions;
    }

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Ljava/time/format/DateTimeFormatterBuilder;toFormatter()Ljava/time/format/DateTimeFormatter;"),
        remap = false)
    private DateTimeFormatter prts$shareStaticSimpleTime(DateTimeFormatterBuilder builder,
                                                         Operation<DateTimeFormatter> original) {
        return PRTS_SIMPLE_TIME;
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$lazyHistoryArray(CallbackInfo ci) {
        if (!this.historyEnabled) {
            this.stateHistory = PRTS_EMPTY_HISTORY;
        }
    }

    @Inject(method = "addTransition", at = @At("HEAD"), remap = false)
    private void prts$invalidateBeforeAddTransition(CallbackInfo ci) {
        prts$notifyMutated();
    }

    @Inject(method = "addTransitionGroup", at = @At("HEAD"), remap = false)
    private void prts$invalidateBeforeAddTransitionGroup(CallbackInfo ci) {
        prts$notifyMutated();
    }

    @Inject(method = "removeTransition", at = @At("HEAD"), remap = false)
    private void prts$invalidateBeforeRemoveTransition(CallbackInfo ci) {
        prts$notifyMutated();
    }

    @Inject(method = "reset()V", at = @At("HEAD"), remap = false)
    private void prts$invalidateBeforeReset(CallbackInfo ci) {
        prts$notifyMutated();
    }

    @Inject(method = "transitionToNext", at = @At("HEAD"), remap = false)
    private void prts$invalidateBeforeTransitionToNext(CallbackInfoReturnable<Boolean> cir) {
        prts$notifyMutated();
    }

    @WrapOperation(
        method = {"checkTransition", "transitionToNext"},
        at = @At(
            value = "INVOKE",
            target = "Lorg/apache/logging/log4j/Logger;warn(Ljava/lang/String;Ljava/lang/Throwable;)V"),
        require = 0,
        remap = false)
    private void prts$rethrowKernelSignalBeforeLog(Logger logger, String message, Throwable thrown,
                                                   Operation<Void> original) {
        prts$rethrowIfKernelSignal(thrown);
        original.call(logger, message, thrown);
    }

    @WrapMethod(method = "onException(Ljava/lang/RuntimeException;)V", remap = false)
    private void prts$preserveDisabledHistoryOnException(RuntimeException e, Operation<Void> original) {
        prts$rethrowIfKernelSignal(e);
        if (KernelSettings.modParallelFast() && !this.historyEnabled && this.stateHistory.length == 0) {
            this.exceptionHandler.accept(e);
            return;
        }
        if (this.stateHistory.length == 0) {
            this.stateHistory = new Component[20];
        }
        original.call(e);
    }

    @Unique
    private static void prts$rethrowIfKernelSignal(Throwable thrown) {
        ModWaveScope.CrossIslandWriteException cross = ModWaveScope.unwrapCrossIslandWrite(thrown);
        if (cross != null) {
            throw cross;
        }
        OwnerReadDemand.ColdChunkPendingSignal cold = OwnerReadDemand.unwrapColdChunkPending(thrown);
        if (cold != null) {
            throw cold;
        }
    }

    @Unique
    private void prts$notifyMutated() {
        if ((Object) this instanceof PrtsStateMachineSkipper.SkipAwareStateMachine aware) {
            aware.prts$onStateMachineMutated();
        }
    }
}
