/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Routes worker AI dropped-item searches through tick-scoped MacroRegionEntitySlice snapshots. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.ai.workers.AbstractEntityAIInteract", remap = false)
public abstract class PrtsMineColoniesAiItemSliceMixin {

    @SuppressWarnings("unchecked")
    @WrapOperation(
        method = "searchForItems(Lnet/minecraft/world/phys/AABB;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
        remap = false)
    private <T extends Entity> List<T> prts$queryWorkerItemsFromSlice(ServerLevel level,
                                                                      Class<T> entityClass,
                                                                      AABB box,
                                                                      Operation<List<T>> original) {
        if (!KernelSettings.modParallelFast() || entityClass != ItemEntity.class || level == null) {
            return original.call(level, entityClass, box);
        }
        return (List<T>) MacroRegionEntitySlice.queryItemEntities(level, box);
    }
}
