/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Guards ChunkCache.getTileEntity against null unloaded chunks and out-of-bounds indices on async pathfinding threads. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.pathfinding.world.ChunkCache", remap = false)
public abstract class PrtsMineColoniesChunkCacheSafeMixin {

    @Shadow(remap = false)
    protected int chunkX;

    @Shadow(remap = false)
    protected int chunkZ;

    @Shadow(remap = false)
    protected LevelChunk[][] chunkArray;

    @Inject(
        method = "getTileEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private void prts$guardNullChunkOnTileLookup(BlockPos pos, LevelChunk.EntityCreationType createType,
                                                 CallbackInfoReturnable<BlockEntity> cir) {
        if (pos == null || this.chunkArray == null) {
            cir.setReturnValue(null);
            return;
        }
        int i = (pos.getX() >> 4) - this.chunkX;
        int j = (pos.getZ() >> 4) - this.chunkZ;
        if (i < 0 || i >= this.chunkArray.length) {
            cir.setReturnValue(null);
            return;
        }
        LevelChunk[] row = this.chunkArray[i];
        if (row == null || j < 0 || j >= row.length || row[j] == null) {
            cir.setReturnValue(null);
        }
    }
}
