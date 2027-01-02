/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Reuses server-side precomputed OBB collision responses during Create ContraptionCollider apply. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.collision.ContinuousOBBCollider", remap = false)
public abstract class PrtsCreateContinuousObbFastMixin {

    @Coerce
    @WrapMethod(
        method = "collideMany(Lcom/simibubi/create/foundation/collision/CollisionList;Lcom/simibubi/create/foundation/collision/CollisionList;Lcom/simibubi/create/foundation/collision/OrientedBB;Lnet/minecraft/world/phys/Vec3;FZ)Lcom/simibubi/create/foundation/collision/ContinuousOBBCollider$CollisionResponse;",
        remap = false)
    private static Object prts$reusePrecomputedObbCollision(
        @Coerce Object colliders,
        @Coerce Object tempColliders,
        @Coerce Object obb,
        Vec3 motion,
        float maxUpStep,
        boolean canStep,
        Operation<Object> original) {
        if (KernelSettings.modParallelFast()) {
            Object cached = PrtsModConcurrency.ContraptionSweptHelper.consumePrecomputedObbResponse();
            if (cached != null) {
                return cached;
            }
        }
        return original.call(colliders, tempColliders, obb, motion, maxUpStep, canStep);
    }
}
