/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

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

/** Backs BuilderBucket.requiredResources with ConcurrentHashMap so couriers and view serialization
 * can inspect bucket counts safely while the builder adjusts required resources. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.buildings.utils.BuilderBucket", remap = false)
public abstract class PrtsMineColoniesBuilderBucketMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<String, Integer> requiredResources;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentBucketResources(CallbackInfo ci) {
        if (!(this.requiredResources instanceof ConcurrentHashMap)) {
            this.requiredResources = this.requiredResources == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.requiredResources);
        }
    }
}
