/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsStateMachineSkipper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Skips provably no-op TickRateStateMachine ticks in O(1) while flushing accumulated countdowns
 * before every due tick or structural mutation to preserve exact vanilla firing semantics. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickRateStateMachine", remap = false)
public abstract class PrtsMineColoniesTickRateStateMachineMixin
    implements PrtsStateMachineSkipper.SkipAwareStateMachine {

    @Shadow(remap = false)
    public static double slownessFactor;

    @Shadow(remap = false)
    private int tickRate;

    @Final
    @Shadow(remap = false)
    private ArrayList<Object> aiBlockingTransitions;

    @Final
    @Shadow(remap = false)
    private ArrayList<Object> stateBlockingTransitions;

    @Final
    @Shadow(remap = false)
    private ArrayList<Object> eventTransitions;

    @Unique
    private final PrtsStateMachineSkipper.SkipState prts$skipState = new PrtsStateMachineSkipper.SkipState();

    @Override
    public void prts$onStateMachineMutated() {
        prts$flushIfPending();
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$exactEmptyTickSkip(Operation<Void> original) {
        if (!KernelSettings.modParallelFast()) {
            prts$flushIfPending();
            original.call();
            return;
        }
        int rate = this.tickRate;
        double slowness = slownessFactor;
        if (this.prts$skipState.trySkipTick(rate, slowness)) {
            return;
        }
        prts$flushIfPending();
        original.call();
        List<?> current = prts$currentList();
        if (current != null) {
            this.prts$skipState.planAfterTick(
                this.tickRate, slownessFactor,
                this.aiBlockingTransitions, this.eventTransitions, this.stateBlockingTransitions, current);
        }
    }

    @Inject(method = "setTickRate(I)V", at = @At("HEAD"), remap = false)
    private void prts$flushBeforeSetTickRate(int tickRate, CallbackInfo ci) {
        prts$flushIfPending();
    }

    @Inject(method = "setCurrentDelay(I)V", at = @At("HEAD"), remap = false)
    private void prts$flushBeforeSetCurrentDelay(int ticksToNext, CallbackInfo ci) {
        prts$flushIfPending();
    }

    @Inject(
        method = "checkTransition(Lcom/minecolonies/api/entity/ai/statemachine/tickratestatemachine/ITickingTransition;)Z",
        at = @At("HEAD"),
        remap = false)
    private void prts$flushBeforeDirectCheckTransition(CallbackInfoReturnable<Boolean> cir) {
        prts$flushIfPending();
    }

    @Unique
    private void prts$flushIfPending() {
        if (this.prts$skipState.hasPending()) {
            this.prts$skipState.flushAndInvalidate(
                this.aiBlockingTransitions, this.eventTransitions, this.stateBlockingTransitions, prts$currentList());
        }
    }

    @Unique
    private List<?> prts$currentList() {
        if ((Object) this instanceof PrtsStateMachineSkipper.BasicStateMachineBridge bridge) {
            return bridge.prts$currentStateTransitions();
        }
        return null;
    }
}
