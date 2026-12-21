/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightStorageBridge;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes SkyDataLayerStorageMap's package-private topSections and currentLowestY to PRTS delta
 * visibility sync without reflection. */
@Mixin(targets = "net.minecraft.world.level.lighting.SkyLightSectionStorage$SkyDataLayerStorageMap")
public abstract class PrtsSkyDataLayerStorageMapMixin implements LightStorageBridge.SkyStorageAccess {

    @Shadow
    int currentLowestY;

    @Shadow
    @Final
    Long2IntOpenHashMap topSections;

    @Override
    public int prts$currentLowestY() {
        return this.currentLowestY;
    }

    @Override
    public Long2IntOpenHashMap prts$topSections() {
        return this.topSections;
    }
}
