/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;

/** Replaces NearestItemSensor live-position TimSort with a single-pass frozen-distance scan over
 * cached item slices so concurrent item movement in neighboring clusters cannot break sorting. */
@Mixin(NearestItemSensor.class)
public abstract class PrtsNearestItemSensorMixin {

    private static final double MAX_WANTED_DIST_SQ = 32.0D * 32.0D;

    @Inject(
        method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)V",
        at = @At("HEAD"),
        cancellable = true)
    private void prts$scanNearestWantedItem(ServerLevel level, Mob entity, CallbackInfo ci) {
        if (!KernelSettings.entityParallel()) {
            return;
        }
        List<ItemEntity> items = MacroRegionEntitySlice.queryItemEntities(
            level, entity.getBoundingBox().inflate(32.0D, 16.0D, 32.0D));
        ItemEntity best = null;
        double bestDistSq = MAX_WANTED_DIST_SQ;
        for (int i = 0, n = items.size(); i < n; i++) {
            ItemEntity item = items.get(i);
            if (!item.isAlive()) {
                continue;
            }
            double distSq = entity.distanceToSqr(item);
            if (distSq >= bestDistSq || Double.isNaN(distSq)) {
                continue;
            }
            if (entity.wantsToPickUp(item.getItem()) && entity.hasLineOfSight(item)) {
                best = item;
                bestDistSq = distSq;
            }
        }
        entity.getBrain().setMemory(MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM, Optional.ofNullable(best));
        ci.cancel();
    }
}
