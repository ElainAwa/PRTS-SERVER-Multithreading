/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.NaturalSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Defers ServerLevel.addFreshEntityWithPassengers calls from parallel NaturalSpawner workers so
 * entity-section and ChunkMap mutations execute sequentially on the world owner thread after the wave. */
@Mixin(NaturalSpawner.class)
public abstract class PrtsNaturalSpawnerParallelMixin {

    @WrapOperation(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)V"))
    private static void prts$deferParallelNaturalSpawn(ServerLevel level, Entity entity,
                                                       Operation<Void> original) {
        if (NaturalSpawnerParallelRuntime.tryDeferSpawn(entity)) {
            return;
        }
        original.call(level, entity);
    }
}
