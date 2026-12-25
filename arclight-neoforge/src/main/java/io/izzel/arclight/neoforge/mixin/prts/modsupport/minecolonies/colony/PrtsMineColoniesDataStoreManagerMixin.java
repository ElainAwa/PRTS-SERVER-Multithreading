/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs StandardDataStoreManager.storeMap with ConcurrentHashMap so concurrent citizen ticks
 * looking up building or job data stores never race on map rehash. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.requestsystem.data.StandardDataStoreManager", remap = false)
public abstract class PrtsMineColoniesDataStoreManagerMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Object> storeMap;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentStoreMap(CallbackInfo ci) {
        this.storeMap = this.storeMap == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.storeMap);
    }
}
