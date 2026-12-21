/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightStorageBridge;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.DataLayerStorageMap;
import net.minecraft.world.level.lighting.LayerLightSectionStorage;
import net.minecraft.world.level.lighting.SkyLightSectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Publishes SkyLightSectionStorage column top-sections incrementally into a primitive-long map so
 * SkyLightSectionStorage.getLightValue(..., false) reads without cloning topSections or boxing. */
@Mixin(SkyLightSectionStorage.class)
@SuppressWarnings("rawtypes")
public abstract class PrtsSkyLightSectionStorageMixin extends LayerLightSectionStorage
        implements LightStorageBridge.VisibleLayerSource {

    protected PrtsSkyLightSectionStorageMixin() {
        super(null, null, null);
    }

    @Unique
    private final ConcurrentLongObjectMap<Integer> prts$visibleTopSections = new ConcurrentLongObjectMap<>(2048);

    @Unique
    private final LongOpenHashSet prts$dirtyTopColumns = new LongOpenHashSet(64);

    @Unique
    private volatile int prts$visibleLowestY = Integer.MAX_VALUE;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$initVisibleSkyLowestY(CallbackInfo ci) {
        if ((Object) this.updatingSectionData instanceof LightStorageBridge.SkyStorageAccess access) {
            this.prts$visibleLowestY = access.prts$currentLowestY();
        }
    }

    @Inject(method = "onNodeAdded(J)V", at = @At("RETURN"))
    private void prts$markTopColumnAdded(long sectionPos, CallbackInfo ci) {
        this.prts$dirtyTopColumns.add(SectionPos.getZeroNode(sectionPos));
    }

    @Inject(method = "onNodeRemoved(J)V", at = @At("RETURN"))
    private void prts$markTopColumnRemoved(long sectionPos, CallbackInfo ci) {
        this.prts$dirtyTopColumns.add(SectionPos.getZeroNode(sectionPos));
    }

    @Override
    public void prts$syncExtraVisible() {
        if (!((Object) this.updatingSectionData instanceof LightStorageBridge.SkyStorageAccess access)) {
            return;
        }
        int lowest = access.prts$currentLowestY();
        this.prts$visibleLowestY = lowest;
        if (this.prts$dirtyTopColumns.isEmpty()) {
            return;
        }
        Long2IntOpenHashMap topMap = access.prts$topSections();
        LongIterator it = this.prts$dirtyTopColumns.iterator();
        while (it.hasNext()) {
            long zeroNode = it.nextLong();
            if (topMap.containsKey(zeroNode)) {
                this.prts$visibleTopSections.put(zeroNode, topMap.get(zeroNode));
            } else {
                this.prts$visibleTopSections.remove(zeroNode);
            }
        }
        this.prts$dirtyTopColumns.clear();
    }

    @WrapMethod(method = "getLightValue(JZ)I")
    private int prts$fastVisibleSkyLightValue(long blockPos, boolean cached,
                                              Operation<Integer> original) {
        if (cached || !KernelSettings.chunkParallelFast()) {
            return original.call(blockPos, cached);
        }
        long sectionPos = SectionPos.blockToSection(blockPos);
        int sectionY = SectionPos.y(sectionPos);
        int lowestY = this.prts$visibleLowestY;
        Integer topObj = this.prts$visibleTopSections.get(SectionPos.getZeroNode(sectionPos));
        int topY = topObj != null ? topObj.intValue() : lowestY;
        if (topY == lowestY || sectionY >= topY) {
            return 15;
        }
        DataLayer layer = this.prts$getVisibleLayer(sectionPos);
        if (layer == null) {
            blockPos = BlockPos.getFlatIndex(blockPos);
            while (layer == null) {
                sectionY++;
                if (sectionY >= topY) {
                    return 15;
                }
                sectionPos = SectionPos.offset(sectionPos, Direction.UP);
                layer = this.prts$getVisibleLayer(sectionPos);
            }
        }
        return layer.get(
            SectionPos.sectionRelative(BlockPos.getX(blockPos)),
            SectionPos.sectionRelative(BlockPos.getY(blockPos)),
            SectionPos.sectionRelative(BlockPos.getZ(blockPos)));
    }
}
