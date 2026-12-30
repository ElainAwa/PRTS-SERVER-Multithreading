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

/** Redirects PropellerActorBehaviour's 8 static mutable Vector3d scratch fields to per-thread vectors. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.propeller.behaviour.PropellerActorBehaviour", remap = false)
public abstract class PrtsAeroPropellerScratchMixin {

    @Unique
    private static final ThreadLocal<Vector3d[]> PRTS_VECS = ThreadLocal.withInitial(() -> new Vector3d[]{
        new Vector3d(), new Vector3d(), new Vector3d(), new Vector3d(),
        new Vector3d(), new Vector3d(), new Vector3d(), new Vector3d()
    });

    @WrapOperation(method = {"pushEntities()V", "spawnParticles()V"}, at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;STORED_MUT_POS:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlStoredMutPos(Operation<Vector3d> original) {
        return PRTS_VECS.get()[0];
    }

    @WrapOperation(method = "pushEntities()V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;STORED_TRANSFORMED_THRUST:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlStoredThrust(Operation<Vector3d> original) {
        return PRTS_VECS.get()[1];
    }

    @WrapOperation(method = "pushEntities()V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;TEMP_CLIP_START:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlClipStart(Operation<Vector3d> original) {
        return PRTS_VECS.get()[2];
    }

    @WrapOperation(method = "pushEntities()V", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;TEMP_CLIP_END:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlClipEnd(Operation<Vector3d> original) {
        return PRTS_VECS.get()[3];
    }

    @WrapOperation(method = "createHitParticle", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;globalThrust:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlGlobalThrust(Operation<Vector3d> original) {
        return PRTS_VECS.get()[4];
    }

    @WrapOperation(method = "createHitParticle", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;relativeDiff:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlRelativeDiff(Operation<Vector3d> original) {
        return PRTS_VECS.get()[5];
    }

    @WrapOperation(method = "createHitParticle", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;normal:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlNormal(Operation<Vector3d> original) {
        return PRTS_VECS.get()[6];
    }

    @WrapOperation(method = "createHitParticle", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/propeller/behaviour/PropellerActorBehaviour;particleVelocity:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlParticleVelocity(Operation<Vector3d> original) {
        return PRTS_VECS.get()[7];
    }
}
