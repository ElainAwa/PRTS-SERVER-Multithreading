/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Incrementally maintains the world's BlockEntityIdentity generations, 6-neighbor
 * DEVICE_TRANSFER_NETWORK graph, and per-tick chunk ticking cache on LevelChunk. */
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkBlockEntityGraphMixin implements BlockEntityParallelRuntime.ChunkTickingCache {

    @Shadow
    @Final
    Level level;

    @Shadow
    public abstract Map<BlockPos, BlockEntity> getBlockEntities();

    @Unique
    private volatile long prts$tickingCachePacked = Long.MIN_VALUE;

    @Override
    public void prts$invalidateTickingCache() {
        this.prts$tickingCachePacked = Long.MIN_VALUE;
    }

    @Override
    public boolean prts$isBoundBlockTickingFast(BlockPos pos, long knownGameTime) {
        Level lvl = this.level;
        if (!(lvl instanceof ServerLevel serverLevel)) {
            return lvl.getWorldBorder().isWithinBounds(pos);
        }
        long now = knownGameTime >= 0L ? knownGameTime : serverLevel.getGameTime();
        long packed = this.prts$tickingCachePacked;
        long prefix = now << 2;
        if ((packed & ~3L) == prefix) {
            int tag = (int) (packed & 3L);
            if (tag == 1) {
                return true;
            }
            if (tag == 2) {
                return false;
            }
        }
        return this.prts$populateTickingCache(serverLevel, pos, now, prefix);
    }

    @Override
    public boolean prts$isBlockTickingFast(BlockPos pos) {
        Level lvl = this.level;
        if (!(lvl instanceof ServerLevel serverLevel)) {
            return lvl.getWorldBorder().isWithinBounds(pos);
        }
        LevelChunk self = (LevelChunk) (Object) this;
        ChunkPos chunkPos = self.getPos();
        if ((pos.getX() >> 4) != chunkPos.x || (pos.getZ() >> 4) != chunkPos.z) {
            return lvl.getWorldBorder().isWithinBounds(pos)
                && self.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING)
                && serverLevel.areEntitiesLoaded(ChunkPos.asLong(pos));
        }
        long now = serverLevel.getGameTime();
        long packed = this.prts$tickingCachePacked;
        long prefix = now << 2;
        if ((packed & ~3L) == prefix) {
            int tag = (int) (packed & 3L);
            if (tag == 1) {
                return true;
            }
            if (tag == 2) {
                return false;
            }
        }
        return this.prts$populateTickingCache(serverLevel, pos, now, prefix);
    }

    @Unique
    private boolean prts$populateTickingCache(ServerLevel serverLevel, BlockPos pos,
                                              long now, long prefix) {
        LevelChunk self = (LevelChunk) (Object) this;
        ChunkPos chunkPos = self.getPos();
        boolean chunkTicking = self.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING)
            && serverLevel.areEntitiesLoaded(chunkPos.toLong());
        if (!chunkTicking) {
            this.prts$tickingCachePacked = prefix | 2L;
            return false;
        }
        WorldBorder border = serverLevel.getWorldBorder();
        int minBlockX = chunkPos.getMinBlockX();
        int minBlockZ = chunkPos.getMinBlockZ();
        if (minBlockX >= border.getMinX() && (minBlockX + 15) < border.getMaxX()
            && minBlockZ >= border.getMinZ() && (minBlockZ + 15) < border.getMaxZ()) {
            this.prts$tickingCachePacked = prefix | 1L;
            return true;
        }
        this.prts$tickingCachePacked = prefix;
        return border.isWithinBounds(pos);
    }

    @Inject(method = "setBlockEntity(Lnet/minecraft/world/level/block/entity/BlockEntity;)V",
        at = @At("RETURN"))
    private void prts$onBlockEntityAdded(BlockEntity blockEntity, CallbackInfo ci) {
        BlockEntityParallelRuntime.onBlockEntityAdded(this.level, blockEntity);
    }

    @Inject(method = "removeBlockEntity(Lnet/minecraft/core/BlockPos;)V",
        at = @At("RETURN"))
    private void prts$onBlockEntityRemoved(BlockPos pos, CallbackInfo ci) {
        BlockEntityParallelRuntime.onBlockEntityRemoved(this.level, pos);
    }

    @Inject(method = "clearAllBlockEntities()V", at = @At("HEAD"))
    private void prts$onClearBlockEntities(CallbackInfo ci) {
        this.prts$tickingCachePacked = Long.MIN_VALUE;
        BlockEntityParallelRuntime.onChunkBlockEntitiesCleared(this.level,
            this.getBlockEntities().keySet());
    }
}
