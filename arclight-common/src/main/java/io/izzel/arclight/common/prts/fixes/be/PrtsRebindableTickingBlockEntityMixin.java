/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;

/** Exposes the backing BlockEntity of LevelChunk$RebindableTickingBlockEntityWrapper. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
public abstract class PrtsRebindableTickingBlockEntityMixin implements BlockEntityParallelRuntime.TickerBridge {

    @Shadow
    private TickingBlockEntity ticker;

    @Override
    @Nullable
    public BlockEntity prts$blockEntity() {
        return this.ticker instanceof BlockEntityParallelRuntime.TickerBridge tb ? tb.prts$blockEntity() : null;
    }
}
