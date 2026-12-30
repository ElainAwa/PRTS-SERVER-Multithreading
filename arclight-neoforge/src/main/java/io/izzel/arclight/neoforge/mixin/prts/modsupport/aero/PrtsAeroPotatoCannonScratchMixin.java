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

/** Redirects MountedPotatoCannonBlockEntity recoil scratch vectors to ThreadLocal vectors. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.mounted_potato_cannon.MountedPotatoCannonBlockEntity", remap = false)
public abstract class PrtsAeroPotatoCannonScratchMixin {

    @Unique
    private static final ThreadLocal<Vector3d[]> PRTS_VECS =
        ThreadLocal.withInitial(() -> new Vector3d[]{new Vector3d(), new Vector3d()});

    @WrapOperation(method = "sable$physicsTick", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/mounted_potato_cannon/MountedPotatoCannonBlockEntity;RECOIL_DIR:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlRecoilDir(Operation<Vector3d> original) {
        return PRTS_VECS.get()[0];
    }

    @WrapOperation(method = "sable$physicsTick", at = @At(value = "FIELD",
        target = "Ldev/eriksonn/aeronautics/content/blocks/mounted_potato_cannon/MountedPotatoCannonBlockEntity;RECOIL_CENTER:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlRecoilCenter(Operation<Vector3d> original) {
        return PRTS_VECS.get()[1];
    }
}
