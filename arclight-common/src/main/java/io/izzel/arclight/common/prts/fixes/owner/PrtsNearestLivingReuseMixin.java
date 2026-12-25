/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Reuses staged neighbour scans when bound, and otherwise serves NearestLivingEntitySensor from
 * the tick-scoped MacroRegionEntitySlice to eliminate redundant O(k^2) section scans in villages. */
@Mixin(NearestLivingEntitySensor.class)
public abstract class PrtsNearestLivingReuseMixin {

    @Shadow
    protected abstract int radiusXZ();

    @Shadow
    protected abstract int radiusY();

    @Inject(method = "doTick", at = @At("HEAD"), cancellable = true)
    private void prts$useStagedNeighbours(ServerLevel level, LivingEntity entity, CallbackInfo ci) {
        if (NativeNeighborStage.bound()) {
            List<LivingEntity> staged = NativeNeighborStage.take();
            if (staged != null) {
                Brain<?> brain = entity.getBrain();
                brain.setMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES, staged);
                brain.setMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
                    new NearestVisibleLivingEntities(entity, staged));
                ci.cancel();
                return;
            }
        }
        if (!KernelSettings.entityParallel()) {
            return;
        }
        List<LivingEntity> nearby = MacroRegionEntitySlice.queryNearestLiving(
            level, entity, this.radiusXZ(), this.radiusY());
        Brain<?> brain = entity.getBrain();
        brain.setMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES, nearby);
        brain.setMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES,
            new NearestVisibleLivingEntities(entity, nearby));
        ci.cancel();
    }
}
