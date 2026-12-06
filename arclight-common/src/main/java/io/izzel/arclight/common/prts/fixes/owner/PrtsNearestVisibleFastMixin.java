/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.List;
import java.util.function.Predicate;

/** Lazily indexes large NearestVisibleLivingEntities lists by entity id so repeated contains()
 * checks run in O(1) instead of scanning 100+ nearby villagers linearly. */
@Mixin(NearestVisibleLivingEntities.class)
public abstract class PrtsNearestVisibleFastMixin {

    @Shadow
    @Final
    private List<LivingEntity> nearbyEntities;

    @Shadow
    @Final
    private Predicate<LivingEntity> lineOfSightTest;

    @Unique
    private IntOpenHashSet prts$idSet;

    @Unique
    private int prts$containsCalls;

    /** @author PRTS @reason Index large nearbyEntities lists lazily for O(1) contains(LivingEntity). */
    @Overwrite
    public boolean contains(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        IntOpenHashSet ids = this.prts$idSet;
        if (ids != null) {
            return ids.contains(entity.getId()) && this.lineOfSightTest.test(entity);
        }
        List<LivingEntity> list = this.nearbyEntities;
        int size = list.size();
        if (size >= 12 && ++this.prts$containsCalls >= 2) {
            ids = new IntOpenHashSet(size * 2);
            for (int i = 0; i < size; i++) {
                ids.add(list.get(i).getId());
            }
            this.prts$idSet = ids;
            return ids.contains(entity.getId()) && this.lineOfSightTest.test(entity);
        }
        return list.contains(entity) && this.lineOfSightTest.test(entity);
    }
}
