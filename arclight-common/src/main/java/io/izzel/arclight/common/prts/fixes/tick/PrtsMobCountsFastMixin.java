/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.entity.MobCategory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes primitive batch increments on LocalMobCapCalculator.MobCounts so createStateParallel
 * avoids per-entity Integer boxing inside Object2IntMap.computeInt. */
@Mixin(targets = "net.minecraft.world.level.LocalMobCapCalculator$MobCounts")
public abstract class PrtsMobCountsFastMixin implements NaturalSpawnerParallelRuntime.MobCountsBridge {

    @Shadow
    @Final
    private Object2IntMap<MobCategory> counts;

    @Override
    public void prts$addMany(MobCategory category, int delta) {
        if (this.counts instanceof Object2IntOpenHashMap<MobCategory> fast) {
            fast.addTo(category, delta);
        } else {
            this.counts.put(category, this.counts.getInt(category) + delta);
        }
    }
}
