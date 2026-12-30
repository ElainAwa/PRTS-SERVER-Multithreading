/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Skips SmartPropellerBlockEntity.spawnParticles on dedicated servers. */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.content.blocks.propeller.small.smart_propeller.SmartPropellerBlockEntity", remap = false)
public abstract class PrtsAeroSmartPropellerGuardMixin {

    @WrapMethod(method = "spawnParticles()V", remap = false)
    private void prts$guardServerSideParticles(Operation<Void> original) {
        Level level = ((BlockEntity) (Object) this).getLevel();
        if (level == null || !level.isClientSide) {
            return;
        }
        original.call();
    }
}
