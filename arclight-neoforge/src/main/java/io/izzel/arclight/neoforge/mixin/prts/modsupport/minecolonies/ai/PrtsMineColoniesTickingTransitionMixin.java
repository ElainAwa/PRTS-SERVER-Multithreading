/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsStateMachineSkipper;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replaces TickingTransition's unsynchronized static tickOffsetVariant counter with a lock-free
 * atomic sequence and exposes remaining-tick accessors for exact empty-tick skipping. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition", remap = false)
public abstract class PrtsMineColoniesTickingTransitionMixin implements PrtsStateMachineSkipper.TickingTransitionBridge {

    @Shadow(remap = false)
    private int tickRate;

    @Shadow(remap = false)
    private int ticksToUpdate;

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "FIELD",
            target = "Lcom/minecolonies/api/entity/ai/statemachine/tickratestatemachine/TickingTransition;tickOffsetVariant:I",
            opcode = Opcodes.GETSTATIC),
        remap = false)
    private int prts$bypassSharedOffsetRead(Operation<Integer> original) {
        return 0;
    }

    @WrapOperation(
        method = "<init>",
        at = @At(
            value = "FIELD",
            target = "Lcom/minecolonies/api/entity/ai/statemachine/tickratestatemachine/TickingTransition;tickOffsetVariant:I",
            opcode = Opcodes.PUTSTATIC),
        remap = false)
    private void prts$bypassSharedOffsetWrite(int value, Operation<Void> original) {
        // Avoid unsynchronized mutation of the shared static offset field across worker threads.
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$assignAtomicTickOffset(CallbackInfo ci) {
        this.ticksToUpdate = PrtsStateMachineSkipper.nextTickOffset(this.tickRate);
    }

    @Override
    public int prts$ticksToUpdate() {
        return this.ticksToUpdate;
    }

    @Override
    public void prts$applyCountdown(int reduction) {
        this.ticksToUpdate -= reduction;
    }
}
