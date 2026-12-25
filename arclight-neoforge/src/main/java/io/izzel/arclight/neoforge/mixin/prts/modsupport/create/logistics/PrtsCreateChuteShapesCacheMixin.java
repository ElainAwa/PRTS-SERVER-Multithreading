/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces ChuteShapes static VoxelShape caches with ConcurrentHashMap for parallel entity/BE reads. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.chute.ChuteShapes", remap = false)
public abstract class PrtsCreateChuteShapesCacheMixin {

    @Shadow(remap = false)
    static Map<Object, Object> cache;

    @Shadow(remap = false)
    static Map<Object, Object> collisionCache;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentChuteShapeCaches(CallbackInfo ci) {
        cache = new ConcurrentHashMap<>();
        collisionCache = new ConcurrentHashMap<>();
    }
}
