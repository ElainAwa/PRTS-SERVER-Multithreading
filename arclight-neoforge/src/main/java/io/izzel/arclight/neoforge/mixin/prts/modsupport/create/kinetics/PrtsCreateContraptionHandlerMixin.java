/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs ContraptionHandler.loadedContraptions per-world maps with ConcurrentHashMap for parallel lookups. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.ContraptionHandler", remap = false)
public abstract class PrtsCreateContraptionHandlerMixin {

    @WrapMethod(method = "lambda$static$0(Lnet/minecraft/world/level/LevelAccessor;)Ljava/util/Map;", remap = false)
    private static Map<Object, Object> prts$useConcurrentLoadedContraptions(LevelAccessor world,
                                                                            Operation<Map<Object, Object>> original) {
        return new ConcurrentHashMap<>();
    }
}
