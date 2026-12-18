/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.entity.MobCategory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.atomic.AtomicIntegerArray;

/** Exposes primitive batch increments and lock-free atomic category counters on
 * LocalMobCapCalculator.MobCounts for NaturalSpawnerParallelRuntime. */
@Mixin(targets = "net.minecraft.world.level.LocalMobCapCalculator$MobCounts")
public abstract class PrtsMobCountsFastMixin implements NaturalSpawnerParallelRuntime.MobCountsBridge {

    @Shadow
    @Final
    private Object2IntMap<MobCategory> counts;

    @Unique
    private final AtomicIntegerArray prts$atomicCounts = new AtomicIntegerArray(MobCategory.values().length);

    @Unique
    private volatile boolean prts$atomicInitialized;

    @Override
    public void prts$syncFromCounts() {
        if (this.prts$atomicInitialized) {
            return;
        }
        synchronized (this) {
            if (this.prts$atomicInitialized) {
                return;
            }
            MobCategory[] cats = MobCategory.values();
            for (int i = 0; i < cats.length; i++) {
                this.prts$atomicCounts.set(i, this.counts.getInt(cats[i]));
            }
            this.prts$atomicInitialized = true;
        }
    }

    @Override
    public int prts$getCount(MobCategory category) {
        return this.counts.getInt(category);
    }

    @Override
    public void prts$addMany(MobCategory category, int delta) {
        if (!this.prts$atomicInitialized) {
            this.prts$syncFromCounts();
        }
        if (this.counts instanceof Object2IntOpenHashMap<MobCategory> fast) {
            fast.addTo(category, delta);
        } else {
            this.counts.put(category, this.counts.getInt(category) + delta);
        }
        this.prts$atomicCounts.addAndGet(category.ordinal(), delta);
    }

    @Override
    public boolean prts$canSpawnAtomic(MobCategory category, int limit) {
        if (this.prts$atomicInitialized) {
            return this.prts$atomicCounts.get(category.ordinal()) < limit;
        }
        return this.counts.getOrDefault(category, 0) < limit;
    }

    @Override
    public void prts$incrementAtomic(MobCategory category) {
        if (!this.prts$atomicInitialized) {
            this.prts$syncFromCounts();
        }
        this.prts$atomicCounts.incrementAndGet(category.ordinal());
    }

    @Override
    public void prts$setCount(MobCategory category, int count) {
        this.counts.put(category, count);
        if (this.prts$atomicInitialized) {
            this.prts$atomicCounts.set(category.ordinal(), count);
        }
    }
}
