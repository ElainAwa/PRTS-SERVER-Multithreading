/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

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

/** Backs PackagerLinkBlockEntity.bulbOffsets with ConcurrentHashMap to prevent concurrent computeIfAbsent races. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity", remap = false)
public abstract class PrtsCreatePackagerLinkCacheMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private static Map<Object, Object> bulbOffsets;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentBulbOffsets(CallbackInfo ci) {
        bulbOffsets = new ConcurrentHashMap<>();
    }
}
