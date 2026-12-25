/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.ai.sensing.NearestVisibleLivingEntitySensor;
import net.minecraft.world.entity.ai.sensing.VillagerHostilesSensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;

/** Accelerates {@link VillagerHostilesSensor} using tick-scoped hostile spatial slices so dense
 * villager clusters skip O(k) non-hostile scans while preserving exact visibility and distance order. */
@Mixin(NearestVisibleLivingEntitySensor.class)
public abstract class PrtsVillagerHostilesSensorMixin {

    @Inject(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$useHostileSliceForVillagers(ServerLevel level, LivingEntity entity, CallbackInfo ci) {
        if (!((Object) this instanceof VillagerHostilesSensor) || !KernelSettings.entityParallel()) {
            return;
        }
        Optional<NearestVisibleLivingEntities> visibleOpt =
            entity.getBrain().getMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES);
        if (visibleOpt.isEmpty()) {
            entity.getBrain().setMemory(MemoryModuleType.NEAREST_HOSTILE, Optional.empty());
            ci.cancel();
            return;
        }
        List<LivingEntity> hostiles = MacroRegionEntitySlice.queryNearbyVillagerHostiles(level, entity, 16, 16);
        if (hostiles.isEmpty()) {
            entity.getBrain().setMemory(MemoryModuleType.NEAREST_HOSTILE, Optional.empty());
            ci.cancel();
            return;
        }
        NearestVisibleLivingEntities visible = visibleOpt.get();
        LivingEntity closest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (int i = 0, n = hostiles.size(); i < n; i++) {
            LivingEntity candidate = hostiles.get(i);
            if (!visible.contains(candidate)) {
                continue;
            }
            double distSq = candidate.distanceToSqr(entity);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                closest = candidate;
            }
        }
        entity.getBrain().setMemory(MemoryModuleType.NEAREST_HOSTILE, Optional.ofNullable(closest));
        ci.cancel();
    }
}
