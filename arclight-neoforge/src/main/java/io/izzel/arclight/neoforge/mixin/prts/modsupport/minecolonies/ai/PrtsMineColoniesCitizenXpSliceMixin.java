/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Routes CitizenExperienceHandler.gatherXp() ExperienceOrb queries through tick-scoped
 * MacroRegionEntitySlice snapshots so citizens avoid repeated EntitySectionStorage scans. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.citizen.citizenhandlers.CitizenExperienceHandler", remap = false)
public abstract class PrtsMineColoniesCitizenXpSliceMixin {

    @SuppressWarnings("unchecked")
    @WrapOperation(
        method = "gatherXp()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
        remap = false)
    private <T extends Entity> List<T> prts$queryXpOrbsFromSlice(Level level,
                                                                 Class<T> entityClass,
                                                                 AABB box,
                                                                 Operation<List<T>> original) {
        if (!KernelSettings.modParallelFast() || entityClass != ExperienceOrb.class || !(level instanceof ServerLevel sl)) {
            return original.call(level, entityClass, box);
        }
        return (List<T>) MacroRegionEntitySlice.queryExperienceOrbs(sl, box);
    }
}
