/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightStorageBridge;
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

import javax.annotation.Nullable;

/** Publishes light-section updates to a lock-free primitive-long map by delta instead of cloning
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
    private final ConcurrentLongObjectMap<DataLayer> prts$visibleLayers = new ConcurrentLongObjectMap<>(4096);

    @Override
    @Nullable
    public DataLayer prts$getVisibleLayer(long sectionPos) {
        return this.prts$visibleLayers.get(sectionPos);
    }

    @Override
    public void prts$syncExtraVisible() {
    }

    @WrapMethod(method = "getDataLayer(JZ)Lnet/minecraft/world/level/chunk/DataLayer;")
    private DataLayer prts$readConcurrentVisibleLayer(long sectionPos, boolean cached,
                                                      Operation<DataLayer> original) {
        if (!cached && KernelSettings.chunkParallelFast()) {
            return this.prts$visibleLayers.get(sectionPos);
        }
        return original.call(sectionPos, cached);
    }

    @WrapOperation(method = "swapSectionMap()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/lighting/DataLayerStorageMap;copy()Lnet/minecraft/world/level/lighting/DataLayerStorageMap;"))
    private M prts$applyDeltaInsteadOfClone(M updating, Operation<M> original) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(updating);
        }
        LongIterator it = this.changedSections.iterator();
        while (it.hasNext()) {
            long sectionPos = it.nextLong();
            DataLayer layer = updating.getLayer(sectionPos);
            if (layer != null) {
                this.prts$visibleLayers.put(sectionPos, layer);
            } else {
                this.prts$visibleLayers.remove(sectionPos);
            }
        }
        this.prts$syncExtraVisible();
        return this.visibleSectionData;
    }
}
