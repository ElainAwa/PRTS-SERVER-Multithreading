/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import it.unimi.dsi.fastutil.longs.LongSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clears dirtyHoldingChunks after SubLevelHoldingChunkMap.saveAll flushes to stop repeated full resaves. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap", remap = false)
public abstract class PrtsSableHoldingChunkSaveFixMixin {

    @Shadow(remap = false)
    @Final
    private LongSet dirtyHoldingChunks;

    @Inject(method = "saveAll()V", at = @At("RETURN"), remap = false)
    private void prts$clearDirtyHoldingChunksAfterSave(CallbackInfo ci) {
        if (this.dirtyHoldingChunks != null && !this.dirtyHoldingChunks.isEmpty()) {
            this.dirtyHoldingChunks.clear();
        }
    }
}
