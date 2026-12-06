/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.PrtsBrainConflictAccess;
import net.minecraft.world.entity.ai.behavior.ShufflingList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

/** Exposes ShufflingList.entries directly so GateBehavior hot loops avoid per-tick Stream allocations. */
@Mixin(ShufflingList.class)
public abstract class PrtsShufflingListAccessMixin<U>
        implements PrtsBrainConflictAccess.ShufflingListAccess<U> {

    @Shadow
    @Final
    protected List<ShufflingList.WeightedEntry<U>> entries;

    @Override
    public List<ShufflingList.WeightedEntry<U>> prts$entries() {
        return this.entries;
    }
}
