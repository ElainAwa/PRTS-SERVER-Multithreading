/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Incrementally maintains the world's BlockEntityIdentity generations and 6-neighbor
 * DEVICE_TRANSFER_NETWORK graph whenever block entities are added, removed, or unloaded. */
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkBlockEntityGraphMixin {

    @Shadow
    @Final
    Level level;

    @Shadow
    public abstract Map<BlockPos, BlockEntity> getBlockEntities();

    @Inject(method = "setBlockEntity(Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
        at = @At("RETURN"))
    private void prts$onBlockEntityAdded(BlockEntity blockEntity, CallbackInfo ci) {
        BlockEntityParallelRuntime.onBlockEntityAdded(this.level, blockEntity);
    }

    @Inject(method = "removeBlockEntity(Lnet/minecraft/core/BlockPos;)V",
        at = @At("HEAD"))
    private void prts$onBlockEntityRemoved(BlockPos pos, CallbackInfo ci) {
        BlockEntityParallelRuntime.onBlockEntityRemoved(this.level, pos);
    }

    @Inject(method = "clearAllBlockEntities()V", at = @At("HEAD"))
    private void prts$onClearBlockEntities(CallbackInfo ci) {
        BlockEntityParallelRuntime.onChunkBlockEntitiesCleared(this.level,
            this.getBlockEntities().keySet());
    }
}
