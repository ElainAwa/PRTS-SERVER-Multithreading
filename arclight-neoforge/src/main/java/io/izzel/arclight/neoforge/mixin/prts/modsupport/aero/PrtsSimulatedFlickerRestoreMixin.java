/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Restores a bounded Create kinetic flicker fuse above Simulated's priority-100000 flicker
 * suppression mixin: transient sub-level transitions remain tolerated below 256, while runaway
 * infinite kinetic flicker loops still trip Create's breaker instead of locking the server thread.
 */
@LoadIfMod(modid = "simulated", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.RotationPropagator", priority = 101000, remap = false)
public abstract class PrtsSimulatedFlickerRestoreMixin {

    @Unique
    private static final int PRTS_BOUNDED_FLICKER_LIMIT = 256;

    @Unique
    private static volatile MethodHandle prts$getFlickerScoreHandle;

    @Unique
    private static volatile boolean prts$getFlickerScoreResolved;

    @Unique
    private static int prts$readRealFlickerScore(Object kineticBe) {
        if (!prts$getFlickerScoreResolved) {
            try {
                Class<?> kbeClass = Class.forName(
                    "com.simibubi.create.content.kinetics.base.KineticBlockEntity",
                    false, kineticBe.getClass().getClassLoader());
                prts$getFlickerScoreHandle = MethodHandles.publicLookup()
                    .findVirtual(kbeClass, "getFlickerScore", MethodType.methodType(int.class));
            } catch (Throwable ignored) {
                prts$getFlickerScoreHandle = null;
            }
            prts$getFlickerScoreResolved = true;
        }
        MethodHandle h = prts$getFlickerScoreHandle;
        if (h == null) {
            return 0;
        }
        try {
            return (int) h.invoke(kineticBe);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    @WrapOperation(
        method = "propagateNewSource",
        at = @At(
            value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;getFlickerScore()I"
        ),
        remap = false)
    private static int prts$restoreBoundedFlickerFuse(@Coerce Object instance, Operation<Integer> original) {
        int realScore = prts$readRealFlickerScore(instance);
        if (realScore >= PRTS_BOUNDED_FLICKER_LIMIT) {
            return realScore;
        }
        return original.call(instance);
    }
}
