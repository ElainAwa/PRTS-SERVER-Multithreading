/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Falls back to the plot root tag for isLightOn when ServerLevelPlot.load reads a legacy/misnested chunk tag. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot", remap = false)
public abstract class PrtsSablePlotLightTagFixMixin {

    @WrapOperation(
        method = "load(Lnet/minecraft/nbt/CompoundTag;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/nbt/CompoundTag;getBoolean(Ljava/lang/String;)Z"
        ),
        remap = false)
    private boolean prts$readRootIsLightOnFallback(CompoundTag chunkTag, String key,
                                                   Operation<Boolean> original,
                                                   @Local(argsOnly = true) CompoundTag rootTag) {
        if ("isLightOn".equals(key) && !chunkTag.contains("isLightOn")
            && rootTag != null && rootTag.contains("isLightOn")) {
            return rootTag.getBoolean("isLightOn");
        }
        return original.call(chunkTag, key);
    }
}
