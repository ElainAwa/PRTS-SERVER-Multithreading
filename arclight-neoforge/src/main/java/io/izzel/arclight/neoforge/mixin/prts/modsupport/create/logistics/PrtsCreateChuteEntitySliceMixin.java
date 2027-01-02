/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Routes ChuteBlockEntity.findEntities(float) item scans through MacroRegionEntitySlice on
 * server worlds without touching ChuteBlockEntity.tick() so optimization addons remain intact. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.chute.ChuteBlockEntity", remap = false)
public abstract class PrtsCreateChuteEntitySliceMixin {

    @WrapOperation(
        method = "findEntities(F)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
        remap = false)
    private List<? extends Entity> prts$scanChuteItemsViaSlice(
        Level level, Class<?> entityClass, AABB area, Operation<List<? extends Entity>> original) {
        if (KernelSettings.modParallelFast() && entityClass == ItemEntity.class && level instanceof ServerLevel serverLevel) {
            return MacroRegionEntitySlice.queryItemEntities(serverLevel, area);
        }
        return original.call(level, entityClass, area);
    }
}
