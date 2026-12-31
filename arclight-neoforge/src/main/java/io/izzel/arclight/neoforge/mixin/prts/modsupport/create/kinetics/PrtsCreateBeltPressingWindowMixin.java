/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Catches a missed single-tick impact window in BeltPressingCallbacks.whenItemHeld when a press
 * just advanced past runningTicks == 120 without observing a belt callback in that cycle. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.press.BeltPressingCallbacks", remap = false)
public abstract class PrtsCreateBeltPressingWindowMixin {

    @WrapOperation(
        method = "whenItemHeld(Lcom/simibubi/create/content/kinetics/belt/transport/TransportedItemStack;Lcom/simibubi/create/content/kinetics/belt/behaviour/TransportedItemStackHandlerBehaviour;Lcom/simibubi/create/content/kinetics/press/PressingBehaviour;)Lcom/simibubi/create/content/kinetics/belt/behaviour/BeltProcessingBehaviour$ProcessingResult;",
        at = @At(
            value = "FIELD",
            target = "Lcom/simibubi/create/content/kinetics/press/PressingBehaviour;runningTicks:I",
            opcode = Opcodes.GETFIELD
        ),
        remap = false)
    private static int prts$catchMissedImpactTick(@Coerce Object behaviour, Operation<Integer> original) {
        int ticks = original.call(behaviour);
        if (behaviour instanceof PrtsModConcurrency.PressBeltCycleBridge bridge) {
            if (ticks == 120) {
                bridge.prts$markBeltProcessedInCycle();
            } else if (bridge.prts$isMissedBeltImpactTick()) {
                bridge.prts$markBeltProcessedInCycle();
                return 120;
            }
        }
        return ticks;
    }
}
