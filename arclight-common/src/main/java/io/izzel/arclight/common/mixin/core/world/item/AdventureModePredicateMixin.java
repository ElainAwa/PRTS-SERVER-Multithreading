/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.item;

import io.izzel.arclight.common.bridge.core.world.item.AdventureModePredicateBridge;
import net.minecraft.advancements.critereon.BlockPredicate;
import net.minecraft.world.item.AdventureModePredicate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(AdventureModePredicate.class)
public abstract class AdventureModePredicateMixin implements AdventureModePredicateBridge {

    @Shadow
    @Final
    private List<BlockPredicate> predicates;

    @Override
    public List<BlockPredicate> bridge$getPredicates() {
        return this.predicates;
    }
}
