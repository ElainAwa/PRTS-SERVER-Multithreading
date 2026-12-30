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

/** Redirects ServerBalloon's 7 static mutable Vector3d scratch fields to per-thread vectors. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.hot_air.balloon.ServerBalloon", remap = false)
public abstract class PrtsAeroServerBalloonScratchMixin {

    @Unique
    private static final ThreadLocal<Vector3d[]> PRTS_VECS = ThreadLocal.withInitial(() -> new Vector3d[]{
        new Vector3d(), new Vector3d(), new Vector3d(), new Vector3d(),
        new Vector3d(), new Vector3d(), new Vector3d()
    });

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;force:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlForce(Operation<Vector3d> original) {
        return PRTS_VECS.get()[0];
    }

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;torque:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlTorque(Operation<Vector3d> original) {
        return PRTS_VECS.get()[1];
    }

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;localAveragePosition:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlLocalAvg(Operation<Vector3d> original) {
        return PRTS_VECS.get()[2];
    }

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;worldCenter:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlWorldCenter(Operation<Vector3d> original) {
        return PRTS_VECS.get()[3];
    }

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;gradient:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlGradient(Operation<Vector3d> original) {
        return PRTS_VECS.get()[4];
    }

    @WrapOperation(method = "applyForces(D)V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;gravity:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlGravity(Operation<Vector3d> original) {
        return PRTS_VECS.get()[5];
    }

    @WrapOperation(
        method = {
            "onRebuilt()V",
            "onHotAirAdded(Lnet/minecraft/core/BlockPos;)V",
            "onHotAirRemoved(Lnet/minecraft/core/BlockPos;)V",
            "onHotAirRemoved(Ljava/lang/Iterable;)V"
        },
        at = @At(value = "FIELD",
            target = "Ldev/eriksonn/aeronautics/content/blocks/hot_air/balloon/ServerBalloon;POSITION_TEMP:Lorg/joml/Vector3d;",
            opcode = Opcodes.GETSTATIC),
        remap = false)
    private Vector3d prts$tlPositionTemp(Operation<Vector3d> original) {
        return PRTS_VECS.get()[6];
    }
}
