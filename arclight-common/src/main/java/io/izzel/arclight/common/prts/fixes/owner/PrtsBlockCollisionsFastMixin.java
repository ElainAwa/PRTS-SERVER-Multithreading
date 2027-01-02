/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.google.common.collect.AbstractIterator;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ScalarBlockCollisionEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Cursor3D;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.BiFunction;

/** Caches the current LevelChunkSection inside BlockCollisions.computeNext and short-circuits
 * empty air sections and empty collision shapes before shape translation, preserving exact vanilla
 * and modded VoxelShape semantics. */
@Mixin(BlockCollisions.class)
public abstract class PrtsBlockCollisionsFastMixin<T> extends AbstractIterator<T> {

    @Shadow
    @Final
    private AABB box;

    @Shadow
    @Final
    private CollisionContext context;

    @Shadow
    @Final
    private Cursor3D cursor;

    @Shadow
    @Final
    private BlockPos.MutableBlockPos pos;

    @Shadow
    @Final
    private VoxelShape entityShape;

    @Shadow
    @Final
    private CollisionGetter collisionGetter;

    @Shadow
    @Final
    private boolean onlySuffocatingBlocks;

    @Shadow
    @Final
    private BiFunction<BlockPos.MutableBlockPos, VoxelShape, T> resultProvider;

    @Shadow
    private BlockGetter getChunk(int x, int z) {
        throw new AssertionError();
    }

    @Unique
    private LevelChunk prts$cachedLevelChunk;

    @Unique
    private int prts$cachedSectionIdx = Integer.MIN_VALUE;

    @Unique
    private LevelChunkSection prts$cachedSection;

    @Unique
    private long[] prts$cachedCollisionBitmap;

    /** @author PRTS @reason Direct section-cached 2-bit bitmap short-circuit preserving exact VoxelShape collision */
    @Overwrite
    protected T computeNext() {
        while (this.cursor.advance()) {
            int x = this.cursor.nextX();
            int y = this.cursor.nextY();
            int z = this.cursor.nextZ();
            int type = this.cursor.getNextType();
            if (type == 3) {
                continue;
            }
            BlockGetter chunk = this.getChunk(x, z);
            if (chunk == null) {
                continue;
            }
            BlockState state;
            if (chunk instanceof LevelChunk lc) {
                int secIdx = lc.getSectionIndex(y);
                if (secIdx < 0) {
                    continue;
                }
                LevelChunkSection[] sections = lc.getSections();
                if (secIdx >= sections.length) {
                    continue;
                }
                LevelChunkSection section;
                long[] bitmap;
                if (lc == this.prts$cachedLevelChunk && secIdx == this.prts$cachedSectionIdx) {
                    section = this.prts$cachedSection;
                    bitmap = this.prts$cachedCollisionBitmap;
                } else {
                    section = sections[secIdx];
                    this.prts$cachedLevelChunk = lc;
                    this.prts$cachedSectionIdx = secIdx;
                    this.prts$cachedSection = section;
                    bitmap = (!this.onlySuffocatingBlocks && KernelSettings.entityParallelFast()
                        && section != null && !section.hasOnlyAir()
                        && (Object) section instanceof ScalarBlockCollisionEngine.SectionCollisionBitmapBridge bridge)
                        ? bridge.prts$ensureCollisionBitmap() : null;
                    this.prts$cachedCollisionBitmap = bitmap;
                }
                if (section == null || section.hasOnlyAir()) {
                    continue;
                }
                int lx = x & 15;
                int ly = y & 15;
                int lz = z & 15;
                if (bitmap != null) {
                    int code = ScalarBlockCollisionEngine.readBitmap(bitmap, lx, ly, lz);
                    if (code == ScalarBlockCollisionEngine.CODE_AIR
                            || code == ScalarBlockCollisionEngine.CODE_EMPTY) {
                        continue;
                    }
                    if (code == ScalarBlockCollisionEngine.CODE_FULL_CUBE) {
                        if (type != 0) {
                            continue;
                        }
                        if (this.box.intersects(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D)) {
                            this.pos.set(x, y, z);
                            return this.resultProvider.apply(this.pos, Shapes.block().move(x, y, z));
                        }
                        continue;
                    }
                }
                state = section.getBlockState(lx, ly, lz);
                if (state.isAir()) {
                    continue;
                }
                this.pos.set(x, y, z);
            } else {
                this.pos.set(x, y, z);
                state = chunk.getBlockState(this.pos);
                if (state.isAir()) {
                    continue;
                }
            }
            if (this.onlySuffocatingBlocks && !state.isSuffocating(chunk, this.pos)) {
                continue;
            }
            if (type == 1 && !state.hasLargeCollisionShape()) {
                continue;
            }
            if (type == 2 && !state.is(Blocks.MOVING_PISTON)) {
                continue;
            }
            VoxelShape shape = state.getCollisionShape(this.collisionGetter, this.pos, this.context);
            if (shape == Shapes.block()) {
                if (this.box.intersects(x, y, z, x + 1.0D, y + 1.0D, z + 1.0D)) {
                    return this.resultProvider.apply(this.pos, shape.move(x, y, z));
                }
            } else if (!shape.isEmpty()) {
                VoxelShape moved = shape.move(x, y, z);
                if (Shapes.joinIsNotEmpty(moved, this.entityShape, BooleanOp.AND)) {
                    return this.resultProvider.apply(this.pos, moved);
                }
            }
        }
        return this.endOfData();
    }
}
