/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs ColonyManager.chunkClaimData and its per-dimension Long2ObjectMaps with concurrent and
 * copy-on-write structures so parallel citizen/colony queries never race on claim maps. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.ColonyManager", remap = false)
public abstract class PrtsMineColoniesColonyManagerMixin {

    @Shadow(remap = false)
    private Map<ResourceKey<Level>, Long2ObjectMap<Object>> chunkClaimData;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentClaimMap(CallbackInfo ci) {
        this.chunkClaimData = this.chunkClaimData == null
            ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.chunkClaimData);
    }

    @WrapMethod(
        method = "lambda$addClaimData$2(Lnet/minecraft/resources/ResourceKey;)Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;",
        remap = false)
    private static Long2ObjectMap<Object> prts$cowAddClaimData(ResourceKey<Level> key,
                                                               Operation<Long2ObjectMap<Object>> original) {
        return PrtsModConcurrency.newCopyOnWriteLong2ObjectMap(null);
    }

    @WrapMethod(
        method = "lambda$getClaimData$3(Lnet/minecraft/resources/ResourceKey;)Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;",
        remap = false)
    private static Long2ObjectMap<Object> prts$cowGetClaimDataMap(ResourceKey<Level> key,
                                                                  Operation<Long2ObjectMap<Object>> original) {
        return PrtsModConcurrency.newCopyOnWriteLong2ObjectMap(null);
    }

    @WrapMethod(
        method = "lambda$getClaimData$5(Lnet/minecraft/resources/ResourceKey;)Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;",
        remap = false)
    private static Long2ObjectMap<Object> prts$cowGetClaimDataSingle(ResourceKey<Level> key,
                                                                     Operation<Long2ObjectMap<Object>> original) {
        return PrtsModConcurrency.newCopyOnWriteLong2ObjectMap(null);
    }

    @WrapMethod(
        method = "lambda$addNewChunk$6(Lnet/minecraft/resources/ResourceKey;)Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;",
        remap = false)
    private static Long2ObjectMap<Object> prts$cowAddNewChunk(ResourceKey<Level> key,
                                                              Operation<Long2ObjectMap<Object>> original) {
        return PrtsModConcurrency.newCopyOnWriteLong2ObjectMap(null);
    }
}
