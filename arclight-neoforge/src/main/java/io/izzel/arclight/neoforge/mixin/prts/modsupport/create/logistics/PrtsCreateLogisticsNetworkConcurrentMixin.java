/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.GlobalPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Backs LogisticsNetwork.totalLinks and loadedLinks with thread-safe concurrent key sets. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packagerLink.LogisticsNetwork", remap = false)
public abstract class PrtsCreateLogisticsNetworkConcurrentMixin {

    @Shadow(remap = false)
    public Set<GlobalPos> totalLinks;

    @Shadow(remap = false)
    public Set<GlobalPos> loadedLinks;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentLinkSets(CallbackInfo ci) {
        if (!(this.totalLinks instanceof ConcurrentHashMap.KeySetView)) {
            Set<GlobalPos> next = ConcurrentHashMap.newKeySet();
            if (this.totalLinks != null) {
                next.addAll(this.totalLinks);
            }
            this.totalLinks = next;
        }
        if (!(this.loadedLinks instanceof ConcurrentHashMap.KeySetView)) {
            Set<GlobalPos> next = ConcurrentHashMap.newKeySet();
            if (this.loadedLinks != null) {
                next.addAll(this.loadedLinks);
            }
            this.loadedLinks = next;
        }
    }
}
