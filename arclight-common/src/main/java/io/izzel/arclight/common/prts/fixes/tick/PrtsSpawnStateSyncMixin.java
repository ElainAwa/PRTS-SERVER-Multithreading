/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.PotentialCalculator;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Set;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** Coordinates SpawnState mob-cap and potential-calculator access during parallel
 * NaturalSpawnerParallelRuntime waves using lock-free atomic category counters and unlocked
 * spawn-cost fast paths, eliminating cross-worker monitor contention with exact vanilla caps. */
@Mixin(NaturalSpawner.SpawnState.class)
public abstract class PrtsSpawnStateSyncMixin implements NaturalSpawnerParallelRuntime.SpawnStateBridge {

    @Shadow
    @Final
    private int spawnableChunkCount;

    @Shadow
    @Final
    private Object2IntOpenHashMap<MobCategory> mobCategoryCounts;

    @Shadow
    @Final
    private PotentialCalculator spawnPotential;

    @Shadow
    @Final
    private LocalMobCapCalculator localMobCapCalculator;

    @Unique
    private AtomicIntegerArray prts$catCounts;

    @Unique
    private Set<EntityType<?>> prts$spawnCostTypes;

    @Override
    public Object2IntOpenHashMap<MobCategory> prts$mobCategoryCounts() {
        return this.mobCategoryCounts;
    }

    @Override
    public PotentialCalculator prts$spawnPotential() {
        return this.spawnPotential;
    }

    @Override
    public int prts$spawnableChunkCount() {
        return this.spawnableChunkCount;
    }

    @Override
    public int[] prts$snapshotCategoryCounts() {
        MobCategory[] cats = MobCategory.values();
        int[] snap = new int[cats.length];
        for (int i = 0; i < cats.length; i++) {
            snap[i] = this.mobCategoryCounts.getInt(cats[i]);
        }
        return snap;
    }

    @Override
    public void prts$restoreCategoryCounts(int[] counts) {
        if (counts == null) {
            return;
        }
        MobCategory[] cats = MobCategory.values();
        int len = Math.min(cats.length, counts.length);
        synchronized (this.mobCategoryCounts) {
            for (int i = 0; i < len; i++) {
                this.mobCategoryCounts.put(cats[i], counts[i]);
            }
        }
        AtomicIntegerArray arr = this.prts$catCounts;
        if (arr != null) {
            for (int i = 0; i < len; i++) {
                arr.set(i, counts[i]);
            }
        }
    }

    @Override
    public NaturalSpawnerParallelRuntime.LocalMobCapBridge prts$localMobCapBridge() {
        return (Object) this.localMobCapCalculator instanceof NaturalSpawnerParallelRuntime.LocalMobCapBridge bridge
            ? bridge : null;
    }

    @Override
    public void prts$prepareParallelReads(Set<EntityType<?>> spawnCostTypes) {
        this.prts$spawnCostTypes = spawnCostTypes;
        MobCategory[] cats = MobCategory.values();
        AtomicIntegerArray arr = new AtomicIntegerArray(cats.length);
        for (int i = 0; i < cats.length; i++) {
            arr.set(i, this.mobCategoryCounts.getInt(cats[i]));
        }
        this.prts$catCounts = arr;
    }

    @Override
    public void prts$ensureParallelReady(Set<EntityType<?>> spawnCostTypes) {
        if (this.prts$catCounts == null) {
            this.prts$prepareParallelReads(spawnCostTypes);
        }
        if ((Object) this.localMobCapCalculator instanceof NaturalSpawnerParallelRuntime.LocalMobCapBridge bridge) {
            bridge.prts$prepareParallelViews();
        }
    }

    @Override
    public boolean prts$canSpawnCategoryParallel(MobCategory classification, ChunkPos pos, int limit) {
        int cap = limit * this.spawnableChunkCount / 289;
        AtomicIntegerArray counts = this.prts$catCounts;
        if (counts != null) {
            if (counts.get(classification.ordinal()) >= cap) {
                return false;
            }
            if ((Object) this.localMobCapCalculator instanceof NaturalSpawnerParallelRuntime.LocalMobCapBridge bridge) {
                return bridge.prts$canSpawnParallel(classification, pos, limit);
            }
        }
        synchronized (this.localMobCapCalculator) {
            int currentCount;
            synchronized (this.mobCategoryCounts) {
                currentCount = this.mobCategoryCounts.getInt(classification);
            }
            return currentCount >= cap ? false : this.localMobCapCalculator.canSpawn(classification, pos);
        }
    }

    @WrapMethod(method = "canSpawnForCategory(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/world/level/ChunkPos;)Z")
    private boolean prts$syncCanSpawnForCategory(MobCategory category, ChunkPos pos,
                                                 Operation<Boolean> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            return original.call(category, pos);
        }
        return prts$canSpawnCategoryParallel(category, pos, category.getMaxInstancesPerChunk());
    }

    @WrapMethod(method = "canSpawn(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/ChunkAccess;)Z")
    private boolean prts$syncCanSpawn(EntityType<?> type, BlockPos pos, ChunkAccess chunk,
                                      Operation<Boolean> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            return original.call(type, pos, chunk);
        }
        Set<EntityType<?>> costTypes = this.prts$spawnCostTypes;
        if (costTypes != null && !costTypes.contains(type)) {
            return true;
        }
        MobSpawnSettings.MobSpawnCost cost = chunk.getNoiseBiome(
            QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()))
            .value().getMobSettings().getMobSpawnCost(type);
        if (cost == null) {
            return true;
        }
        double charge = cost.charge();
        synchronized (this.spawnPotential) {
            return this.spawnPotential.getPotentialEnergyChange(pos, charge) <= cost.energyBudget();
        }
    }

    @WrapMethod(method = "afterSpawn(Lnet/minecraft/world/entity/Mob;Lnet/minecraft/world/level/chunk/ChunkAccess;)V")
    private void prts$syncAfterSpawn(Mob mob, ChunkAccess chunk, Operation<Void> original) {
        if (!NaturalSpawnerParallelRuntime.isWorkerActive()) {
            original.call(mob, chunk);
            return;
        }
        EntityType<?> type = mob.getType();
        BlockPos pos = mob.blockPosition();
        double charge = 0.0D;
        Set<EntityType<?>> costTypes = this.prts$spawnCostTypes;
        if (costTypes == null || costTypes.contains(type)) {
            MobSpawnSettings.MobSpawnCost cost = chunk.getNoiseBiome(
                QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()))
                .value().getMobSettings().getMobSpawnCost(type);
            if (cost != null) {
                charge = cost.charge();
            }
        }
        if (charge != 0.0D) {
            synchronized (this.spawnPotential) {
                this.spawnPotential.addCharge(pos, charge);
            }
        }
        MobCategory cat = NaturalSpawnerParallelRuntime.classificationOf(mob);
        AtomicIntegerArray counts = this.prts$catCounts;
        if (counts != null) {
            counts.incrementAndGet(cat.ordinal());
        }
        synchronized (this.mobCategoryCounts) {
            this.mobCategoryCounts.addTo(cat, 1);
        }
        ChunkPos chunkPos = new ChunkPos(pos);
        if ((Object) this.localMobCapCalculator instanceof NaturalSpawnerParallelRuntime.LocalMobCapBridge bridge) {
            bridge.prts$addMobParallel(chunkPos, cat);
        } else {
            synchronized (this.localMobCapCalculator) {
                this.localMobCapCalculator.addMob(chunkPos, cat);
            }
        }
    }
}
