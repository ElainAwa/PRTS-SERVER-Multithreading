/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ScalarBlockCollisionEngine;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Lazily caches the immutable 2-bit collision class on each BlockState instance. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class PrtsBlockStateCollisionClassMixin
    implements ScalarBlockCollisionEngine.BlockStateCollisionClassBridge {

    @Unique
    private byte prts$collisionClass = -1;

    @Override
    public int prts$collisionClass() {
        byte cached = this.prts$collisionClass;
        if (cached >= 0) {
            return cached;
        }
        int computed = ScalarBlockCollisionEngine.classifyBlockState((BlockState) (Object) this);
        this.prts$collisionClass = (byte) computed;
        return computed;
    }
}
