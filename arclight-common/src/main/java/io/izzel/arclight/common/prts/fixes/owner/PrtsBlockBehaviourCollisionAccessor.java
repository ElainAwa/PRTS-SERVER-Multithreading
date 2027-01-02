/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ScalarBlockCollisionEngine;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes {@code BlockBehaviour.hasCollision} without reflection for 2-bit collision classification. */
@Mixin(BlockBehaviour.class)
public abstract class PrtsBlockBehaviourCollisionAccessor implements ScalarBlockCollisionEngine.BlockCollisionFlagBridge {

    @Shadow
    @Final
    protected boolean hasCollision;

    @Override
    public boolean prts$hasCollision() {
        return this.hasCollision;
    }
}
