/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;

/** Exposes the backing BlockEntity of LevelChunk$BoundTickingBlockEntity for O(1) parallel admission. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class PrtsBoundTickingBlockEntityMixin implements BlockEntityParallelRuntime.TickerBridge {

    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Override
    @Nullable
    public BlockEntity prts$blockEntity() {
        return this.blockEntity;
    }
}
