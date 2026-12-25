/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.GolemSensor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Optional;

/** Eliminates Stream allocation and dense non-golem linear scans in {@link GolemSensor} using
 * the per-section golem slice and zero-allocation indexed fallback loops. */
@Mixin(GolemSensor.class)
public abstract class PrtsGolemSensorMixin {

    @Inject(method = "checkForNearbyGolem(Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("HEAD"), cancellable = true)
    private static void prts$fastCheckForNearbyGolem(LivingEntity entity, CallbackInfo ci) {
        if (!KernelSettings.entityParallel()) {
            return;
        }
        Optional<List<LivingEntity>> mem = entity.getBrain().getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES);
        if (mem.isEmpty()) {
            ci.cancel();
            return;
        }
        if (entity.level() instanceof ServerLevel sl
            && !MacroRegionEntitySlice.hasAnyGolemInRadius(sl, entity, 32)) {
            ci.cancel();
            return;
        }
        List<LivingEntity> list = mem.get();
        for (int i = 0, n = list.size(); i < n; i++) {
            LivingEntity other = list.get(i);
            if (other != null && other.getType() == EntityType.IRON_GOLEM) {
                GolemSensor.golemDetected(entity);
                break;
            }
        }
        ci.cancel();
    }
}
