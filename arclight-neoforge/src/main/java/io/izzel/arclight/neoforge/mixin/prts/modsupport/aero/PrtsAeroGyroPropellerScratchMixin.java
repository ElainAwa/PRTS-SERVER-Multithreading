/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.joml.Vector3d;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Redirects GyroscopicPropellerBearingBlockEntity.PHYSICS_THRUST to a ThreadLocal vector. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.propeller.bearing.gyroscopic_propeller_bearing.GyroscopicPropellerBearingBlockEntity", remap = false)
public abstract class PrtsAeroGyroPropellerScratchMixin {

    @Unique
    private static final ThreadLocal<Vector3d> PRTS_THRUST = ThreadLocal.withInitial(Vector3d::new);

    @WrapOperation(method = "sable$physicsTick", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/bearing/gyroscopic_propeller_bearing/GyroscopicPropellerBearingBlockEntity;PHYSICS_THRUST:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlPhysicsThrust(Operation<Vector3d> original) {
        return PRTS_THRUST.get();
    }
}
