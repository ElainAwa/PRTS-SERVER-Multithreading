/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsWarehouseItemIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.List;

/** Narrows TileEntityWareHouse container iteration to only racks containing the queried Item via
 * WrapOperation on getContainers(), keeping TAIL hooks (e.g. external storage compat) intact. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.tileentities.TileEntityWareHouse", remap = false)
public abstract class PrtsMineColoniesWarehouseIndexMixin {

    @WrapOperation(
        method = "hasMatchingItemStackInWarehouse(Lnet/minecraft/world/item/ItemStack;IZZI)Z",
        at = @At(
            value = "INVOKE",
            target = "Lcom/minecolonies/api/colony/buildings/IBuilding;getContainers()Ljava/util/List;"),
        remap = false)
    private List<BlockPos> prts$narrowWarehouseItemMatch(@Coerce Object building,
                                                         Operation<List<BlockPos>> original,
                                                         @Local(argsOnly = true) ItemStack itemStack,
                                                         @Local(argsOnly = true, ordinal = 0) int count,
                                                         @Local(argsOnly = true, ordinal = 1) int leftOver) {
        List<BlockPos> all = original.call(building);
        if (!KernelSettings.modParallel() || !PrtsWarehouseItemIndex.isEnabled()
            || itemStack == null || itemStack.isEmpty() || count + leftOver <= 0) {
            return all;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return all;
        }
        return PrtsWarehouseItemIndex.candidatesForItem(level, self.getBlockPos(), all, itemStack.getItem());
    }

    @WrapOperation(
        method = "getPositionOfChestWithItemStack(Lnet/minecraft/world/item/ItemStack;)Lcom/minecolonies/api/tileentities/AbstractTileEntityRack;",
        at = @At(
            value = "INVOKE",
            target = "Lcom/minecolonies/api/colony/buildings/IBuilding;getContainers()Ljava/util/List;"),
        remap = false)
    private List<BlockPos> prts$narrowWarehouseRackLookup(@Coerce Object building,
                                                          Operation<List<BlockPos>> original,
                                                          @Local(argsOnly = true) ItemStack stack) {
        List<BlockPos> all = original.call(building);
        if (!KernelSettings.modParallel() || !PrtsWarehouseItemIndex.isEnabled()
            || stack == null || stack.isEmpty()) {
            return all;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return all;
        }
        return PrtsWarehouseItemIndex.candidatesForItem(level, self.getBlockPos(), all, stack.getItem());
    }
}
