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

/** Backs RedstoneLinkNetworkHandler.Frequency.simpleFrequencies with ConcurrentHashMap for safe concurrent lookups. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.redstone.link.RedstoneLinkNetworkHandler$Frequency", remap = false)
public abstract class PrtsCreateRedstoneFrequencyCacheMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private static Map<Object, Object> simpleFrequencies;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentSimpleFrequencies(CallbackInfo ci) {
        simpleFrequencies = new ConcurrentHashMap<>();
    }
}
