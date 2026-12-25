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

/** Backs FluidTransportBehaviour.interfaceTransfer per-world maps with ConcurrentHashMap so fluid
 * pipes in distinct islands never corrupt shared interface transfer tables. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.fluids.FluidTransportBehaviour", remap = false)
public abstract class PrtsCreateFluidTransportMixin {

    @WrapMethod(method = "lambda$static$4(Lnet/minecraft/world/level/LevelAccessor;)Ljava/util/Map;",
        remap = false)
    private static Map<Object, Object> prts$useConcurrentInterfaceTransferMap(LevelAccessor world,
                                                                              Operation<Map<Object, Object>> original) {
        return new ConcurrentHashMap<>();
    }
}
