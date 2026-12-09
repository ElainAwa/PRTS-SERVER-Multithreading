/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.light.LightStorageBridge;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.concurrent.ConcurrentHashMap;

/** Publishes light-section updates to a lock-free ConcurrentHashMap by delta instead of cloning
 * the entire world's Long2ObjectOpenHashMap on every LayerLightSectionStorage.swapSectionMap(). */
@Mixin(LayerLightSectionStorage.class)
public abstract class PrtsLightSectionStorageMixin<M extends DataLayerStorageMap<M>>
        implements LightStorageBridge.VisibleLayerSource {

    @Shadow
    protected volatile M visibleSectionData;

    @Shadow
    @Final
    protected M updatingSectionData;

    @Shadow
    @Final
    protected LongSet changedSections;

    @Unique
    private final ConcurrentHashMap<Long, DataLayer> prts$visibleLayers = new ConcurrentHashMap<>(4096);

    @Override
    @Nullable
    public DataLayer prts$getVisibleLayer(long sectionPos) {
        return this.prts$visibleLayers.get(LightStorageBridge.mixKey(sectionPos));
    }

    @Override
    public void prts$syncExtraVisible() {
    }

    @Inject(method = "getDataLayer(JZ)Lnet/minecraft/world/level/chunk/DataLayer;",
        at = @At("HEAD"), cancellable = true)
    private void prts$readConcurrentVisibleLayer(long sectionPos, boolean cached,
                                                 CallbackInfoReturnable<DataLayer> cir) {
        if (!cached && KernelSettings.chunkParallelFast()) {
            cir.setReturnValue(this.prts$visibleLayers.get(LightStorageBridge.mixKey(sectionPos)));
        }
    }

    @Redirect(method = "swapSectionMap()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/lighting/DataLayerStorageMap;copy()Lnet/minecraft/world/level/lighting/DataLayerStorageMap;"))
    private M prts$applyDeltaInsteadOfClone(M updating) {
        if (!KernelSettings.chunkParallelFast()) {
            return updating.copy();
        }
        LongIterator it = this.changedSections.iterator();
        while (it.hasNext()) {
            long sectionPos = it.nextLong();
            long key = LightStorageBridge.mixKey(sectionPos);
            DataLayer layer = updating.getLayer(sectionPos);
            if (layer != null) {
                this.prts$visibleLayers.put(key, layer);
            } else {
                this.prts$visibleLayers.remove(key);
            }
        }
        this.prts$syncExtraVisible();
        return this.visibleSectionData;
    }
}
