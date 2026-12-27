/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Guards Entity border-chunk queries (isInWall, touchingUnloadedChunk, checkInsideBlocks,
 * spawnSprintParticle) so entities near generating chunks never stall workers or the server thread. */
@Mixin(Entity.class)
public abstract class PrtsUnloadedChunkEntityGuardMixin {

    @Shadow
    public boolean noPhysics;

    @Shadow
    private EntityDimensions dimensions;

    @Shadow
    public abstract Level level();

    @Shadow
    public abstract Vec3 getEyePosition();

    @Shadow
    public abstract AABB getBoundingBox();

    @WrapMethod(method = "spawnSprintParticle()V")
    private void prts$skipServerSprintParticle(Operation<Void> original) {
        if (KernelSettings.entityParallelFast() && this.level() instanceof ServerLevel) {
            return;
        }
        original.call();
    }

    @WrapOperation(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockStatesIfLoaded(Lnet/minecraft/world/phys/AABB;)Ljava/util/stream/Stream;"))
    private java.util.stream.Stream<BlockState> prts$requireFullChunksForMoveBlockStates(
            Level level, AABB box, Operation<java.util.stream.Stream<BlockState>> original) {
        if (!KernelSettings.entityParallelFast() || !(level instanceof ServerLevel serverLevel)) {
            return original.call(level, box);
        }
        int minCx = Mth.floor(box.minX) >> 4;
        int maxCx = Mth.floor(box.maxX) >> 4;
        int minCz = Mth.floor(box.minZ) >> 4;
        int maxCz = Mth.floor(box.maxZ) >> 4;
        PrtsChunkMapAccessor map = (PrtsChunkMapAccessor) serverLevel.getChunkSource().chunkMap;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                ChunkHolder holder = map.prts$visibleChunk(ChunkPos.asLong(cx, cz));
                if (holder == null || holder.getChunkIfPresent(ChunkStatus.FULL) == null) {
                    return java.util.stream.Stream.empty();
                }
            }
        }
        return level.getBlockStates(box);
    }

    @WrapOperation(method = "updateFluidOnEyes()V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;"))
    private net.minecraft.world.level.material.FluidState prts$requireFullChunkForFluidOnEyes(
            Level level, BlockPos pos, Operation<net.minecraft.world.level.material.FluidState> original) {
        if (!KernelSettings.entityParallelFast() || !(level instanceof ServerLevel serverLevel)) {
            return original.call(level, pos);
        }
        PrtsChunkMapAccessor map = (PrtsChunkMapAccessor) serverLevel.getChunkSource().chunkMap;
        ChunkHolder holder = map.prts$visibleChunk(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (holder == null) {
            return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();
        }
        var chunk = holder.getChunkIfPresent(ChunkStatus.FULL);
        if (chunk instanceof LevelChunk lc) {
            return lc.getFluidState(pos);
        }
        return net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();
    }

    @WrapOperation(method = "checkInsideBlocks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;hasChunksAt(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean prts$requireFullChunksForInsideBlocks(Level level, BlockPos from, BlockPos to,
                                                         Operation<Boolean> original) {
        if (!KernelSettings.entityParallelFast() || !(level instanceof ServerLevel serverLevel)) {
            return original.call(level, from, to);
        }
        int minCx = from.getX() >> 4;
        int maxCx = to.getX() >> 4;
        int minCz = from.getZ() >> 4;
        int maxCz = to.getZ() >> 4;
        PrtsChunkMapAccessor map = (PrtsChunkMapAccessor) serverLevel.getChunkSource().chunkMap;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                ChunkHolder holder = map.prts$visibleChunk(ChunkPos.asLong(cx, cz));
                if (holder == null || holder.getChunkIfPresent(ChunkStatus.FULL) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    @WrapMethod(method = "touchingUnloadedChunk()Z")
    private boolean prts$fastLoadedTouchingUnloadedChunk(Operation<Boolean> original) {
        if (!KernelSettings.entityParallelFast()) {
            return original.call();
        }
        Level lvl = this.level();
        if (!(lvl instanceof ServerLevel serverLevel)) {
            return original.call();
        }
        AABB box = this.getBoundingBox();
        int minCx = Mth.floor(box.minX - 1.0D) >> 4;
        int maxCx = Mth.ceil(box.maxX + 1.0D) >> 4;
        int minCz = Mth.floor(box.minZ - 1.0D) >> 4;
        int maxCz = Mth.ceil(box.maxZ + 1.0D) >> 4;
        PrtsChunkMapAccessor map = (PrtsChunkMapAccessor) serverLevel.getChunkSource().chunkMap;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                ChunkHolder holder = map.prts$visibleChunk(ChunkPos.asLong(cx, cz));
                if (holder == null || holder.getChunkIfPresent(ChunkStatus.FULL) == null) {
                    return true;
                }
            }
        }
        return false;
    }

    @WrapMethod(method = "isInWall()Z")
    private boolean prts$fastLoadedIsInWall(Operation<Boolean> original) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return original.call();
        }
        Level lvl = this.level();
        if (!(lvl instanceof ServerLevel serverLevel)) {
            return original.call();
        }
        if (this.noPhysics) {
            return false;
        }
        float w = this.dimensions.width() * 0.8F;
        AABB eyeBox = AABB.ofSize(this.getEyePosition(), w, 1.0E-6D, w);
        int minX = Mth.floor(eyeBox.minX);
        int minY = Mth.floor(eyeBox.minY);
        int minZ = Mth.floor(eyeBox.minZ);
        int maxX = Mth.floor(eyeBox.maxX);
        int maxY = Mth.floor(eyeBox.maxY);
        int maxZ = Mth.floor(eyeBox.maxZ);
        ServerChunkCache chunkSource = serverLevel.getChunkSource();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int lastCx = Integer.MIN_VALUE;
        int lastCz = Integer.MIN_VALUE;
        LevelChunk chunk = null;
        for (int x = minX; x <= maxX; x++) {
            int cx = x >> 4;
            for (int z = minZ; z <= maxZ; z++) {
                int cz = z >> 4;
                if (cx != lastCx || cz != lastCz) {
                    chunk = chunkSource.getChunkNow(cx, cz);
                    lastCx = cx;
                    lastCz = cz;
                }
                if (chunk == null) {
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(x, y, z);
                    BlockState state = chunk.getBlockState(cursor);
                    if (!state.isAir() && state.isSuffocating(serverLevel, cursor)
                        && Shapes.joinIsNotEmpty(
                            state.getCollisionShape(serverLevel, cursor).move(x, y, z),
                            Shapes.create(eyeBox), BooleanOp.AND)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
