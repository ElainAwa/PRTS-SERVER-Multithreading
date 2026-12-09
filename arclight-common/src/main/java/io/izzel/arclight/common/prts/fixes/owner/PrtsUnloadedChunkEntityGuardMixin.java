/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Zero-allocation Entity.isInWall fast path that checks only already-loaded chunks so entities or
 * newly teleported players near generating chunks never stall the main thread on sync chunk loads. */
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

    @Inject(method = "isInWall()Z", at = @At("HEAD"), cancellable = true)
    private void prts$fastLoadedIsInWall(CallbackInfoReturnable<Boolean> cir) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        Level lvl = this.level();
        if (!(lvl instanceof ServerLevel serverLevel)) {
            return;
        }
        if (this.noPhysics) {
            cir.setReturnValue(false);
            return;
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
                        cir.setReturnValue(true);
                        return;
                    }
                }
            }
        }
        cir.setReturnValue(false);
    }
}
