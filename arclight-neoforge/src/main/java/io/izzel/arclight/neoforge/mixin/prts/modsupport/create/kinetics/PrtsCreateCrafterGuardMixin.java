/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Guards Create's ConnectedInputHandler.toggleConnection when a connected MechanicalCrafter
 * controller block entity was already removed during bulk break, wrenching, or schematic placement. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.crafter.ConnectedInputHandler", remap = false)
public abstract class PrtsCreateCrafterGuardMixin {

    @WrapMethod(method = "toggleConnection", remap = false)
    private static void prts$guardMissingController(Level world, BlockPos pos1, BlockPos pos2,
                                                    Operation<Void> original) {
        try {
            original.call(world, pos1, pos2);
        } catch (NullPointerException ignored) {
            // Treat missing controller as already disconnected instead of aborting block removal.
        }
    }
}
