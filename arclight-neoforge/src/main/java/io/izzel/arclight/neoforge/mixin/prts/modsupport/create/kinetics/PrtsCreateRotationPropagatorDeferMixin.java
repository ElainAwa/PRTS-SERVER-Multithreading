/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Catches direct RotationPropagator.handleAdded calls from third-party kinetic addons on parallel
 * ModWaveScope workers and defers network propagation to end-of-wave host execution. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.RotationPropagator", remap = false)
public abstract class PrtsCreateRotationPropagatorDeferMixin {

    @WrapMethod(
        method = "handleAdded(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)V",
        remap = false)
    private static void prts$deferWorkerHandleAdded(Level worldIn, BlockPos pos, @Coerce Object addedTE,
                                                    Operation<Void> original) {
        if (ModWaveScope.active() && worldIn != null && !worldIn.isClientSide && addedTE != null) {
            BlockPos immutable = pos != null ? pos.immutable() : null;
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (addedTE instanceof BlockEntity be && be.isRemoved()) {
                    return;
                }
                original.call(worldIn, immutable, addedTE);
            });
            return;
        }
        original.call(worldIn, pos, addedTE);
    }
}
