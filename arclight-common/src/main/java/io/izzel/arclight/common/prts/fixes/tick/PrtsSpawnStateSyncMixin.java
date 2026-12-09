/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.PotentialCalculator;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Serializes SpawnState mob-cap and potential-calculator mutations only when called from a
 * parallel NaturalSpawnerParallelRuntime worker, preserving exact vanilla spawn caps, and exposes
 * backing maps for parallel createState population. */
@Mixin(NaturalSpawner.SpawnState.class)
public abstract class PrtsSpawnStateSyncMixin implements NaturalSpawnerParallelRuntime.SpawnStateBridge {

    @Shadow
    @Final
    private Object2IntOpenHashMap<MobCategory> mobCategoryCounts;

    @Shadow
    @Final
    private PotentialCalculator spawnPotential;

    @Override
    public Object2IntOpenHashMap<MobCategory> prts$mobCategoryCounts() {
        return this.mobCategoryCounts;
    }

    @Override
    public PotentialCalculator prts$spawnPotential() {
        return this.spawnPotential;
    }

    @WrapMethod(method = "canSpawnForCategory(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/world/level/ChunkPos;)Z")
    private boolean prts$syncCanSpawnForCategory(MobCategory category, ChunkPos pos,
                                                 Operation<Boolean> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            return original.call(category, pos);
        }
        synchronized (this) {
            return original.call(category, pos);
        }
    }

    @WrapMethod(method = "canSpawn(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/ChunkAccess;)Z")
    private boolean prts$syncCanSpawn(EntityType<?> type, BlockPos pos, ChunkAccess chunk,
                                      Operation<Boolean> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            return original.call(type, pos, chunk);
        }
        synchronized (this) {
            return original.call(type, pos, chunk);
        }
    }

    @WrapMethod(method = "afterSpawn(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/level/chunk/ChunkAccess;)V")
    private void prts$syncAfterSpawn(Mob mob, ChunkAccess chunk, Operation<Void> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            original.call(mob, chunk);
            return;
        }
        synchronized (this) {
            original.call(mob, chunk);
        }
    }
}
