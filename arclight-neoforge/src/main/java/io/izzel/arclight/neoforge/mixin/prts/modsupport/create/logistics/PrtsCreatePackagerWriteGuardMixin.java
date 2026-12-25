/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/** Prevents PackagerBlockEntity.write from aborting full NBT serialization when InventorySummary
 * contains an unencodable empty item entry and CatnipCodecUtils.encode returns Optional.empty(). */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packager.PackagerBlockEntity", remap = false)
public abstract class PrtsCreatePackagerWriteGuardMixin {

    @WrapOperation(
        method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At(value = "INVOKE", target = "Ljava/util/Optional;orElseThrow()Ljava/lang/Object;"),
        remap = false)
    private Object prts$fallbackEmptySummaryOnEncodeFailure(Optional<?> instance, Operation<Object> original) {
        return instance.isPresent() ? original.call(instance) : new CompoundTag();
    }
}
