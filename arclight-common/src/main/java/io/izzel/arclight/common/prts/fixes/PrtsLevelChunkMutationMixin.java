/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Own a block write's section right at the real LevelChunk mutation. The enclosing Level.setBlock
 * frame already holds the section and owns any declared claim, so this frame nests on the same
 * token, never re-judges a claim, and only adds the section right when a writer reaches LevelChunk
 * directly. Whether the write landed is read from the real setter's own result: a previous state is
 * returned only for a reference replacement, and the requested state is read back as the witness. */
package io.izzel.arclight.common.prts.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(LevelChunk.class)
public abstract class PrtsLevelChunkMutationMixin {

    /** Per-chunk lock guarding 2D column-wide metadata (Heightmap, ChunkSkyLightSources) only when
     * concurrent 3D section sub-shards execute in the same chunk; uncontended/unacquired on 2D paths. */
    @Unique
    private final Object prts$columnMetaLock = new Object();

    @WrapOperation(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;"),
        require = 1)
    private BlockState prts$ownChunkMutation(LevelChunkSection section, int localX, int localY, int localZ,
                                             BlockState state, Operation<BlockState> original,
                                             @Local(argsOnly = true) BlockPos pos) {
        if (!PrtsWorldWriteTaps.installed()) {
            return original.call(section, localX, localY, localZ, state);
        }
        LevelChunk chunk = (LevelChunk) (Object) this;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        Level level = chunk.getLevel();
        PrtsWorldWriteTaps.Decision decision = PrtsWorldWriteTaps.beginSectionMutation(level, x, y, z);
        boolean judged = decision.judge();
        if (judged) {
            String worldId = level.dimension().location().toString();
            if (!decision.admitLazy(level, worldId, () -> null)) {
                decision.abort(level);
                return state;
            }
        }
        try {
            BlockState previous = original.call(section, localX, localY, localZ, state);
            if (judged) {
                BlockState current = section.getBlockState(localX, localY, localZ);
                // Confirm the section replacement immediately before onRemove/onPlace callbacks run
                // so nested block updates in the same section see the updated revision.
                boolean applied = previous != null && previous != state && current == state;
                decision.complete(level, x, y, z, current, applied);
            }
            return previous;
        } catch (Throwable thrown) {
            try {
                decision.abort(level, thrown);
            } catch (Throwable cleanup) {
                thrown.addSuppressed(cleanup);
            }
            throw thrown;
        }
    }

    @Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("HEAD"))
    private void prts$failClosedDirectSectionSetBlockState(BlockPos pos, BlockState state, boolean isMoving,
                                                           CallbackInfoReturnable<BlockState> cir) {
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.isSectionScoped() && pos != null) {
            // Level.setBlock already fails closed on section-scoped writes; guard direct
            // LevelChunk.setBlockState mutations against heightmap/skylight/tickersInLevel races.
            throw scope.failClosedSectionEscape(pos);
        }
    }

    @Inject(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At("RETURN"),
        require = 1)
    private void prts$bumpDirtyRevisionOnBlockChange(BlockPos pos, BlockState state, boolean isMoving,
                                                     CallbackInfoReturnable<BlockState> cir) {
        if (cir.getReturnValue() != null) {
            ((SaveParallelRuntime.DirtyRevision) this).prts$markDirtyRevision();
        }
    }

    @WrapOperation(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/Heightmap;update(IIILnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean prts$guardSectionHeightmapUpdate(Heightmap heightmap, int x, int y, int z,
                                                     BlockState state, Operation<Boolean> original) {
        if (ModWaveScope.isSectionScopedActive()) {
            synchronized (this.prts$columnMetaLock) {
                return original.call(heightmap, x, y, z, state);
            }
        }
        return original.call(heightmap, x, y, z, state);
    }

    @WrapOperation(
        method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/ChunkSkyLightSources;update(Lnet/minecraft/world/level/BlockGetter;III)Z"))
    private boolean prts$guardSectionSkyLightSourcesUpdate(ChunkSkyLightSources sources, BlockGetter level,
                                                           int x, int y, int z, Operation<Boolean> original) {
        if (ModWaveScope.isSectionScopedActive()) {
            synchronized (this.prts$columnMetaLock) {
                return original.call(sources, level, x, y, z);
            }
        }
        return original.call(sources, level, x, y, z);
    }

    @Inject(method = "setBlockEntity(Lnet/minecraft/world/level/block/entity/BlockEntity;)V", at = @At("HEAD"))
    private void prts$failClosedSectionSetBlockEntity(BlockEntity blockEntity, CallbackInfo ci) {
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.isSectionScoped() && blockEntity != null) {
            throw scope.failClosedSectionEscape(blockEntity.getBlockPos());
        }
    }

    @Inject(method = "removeBlockEntity(Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"))
    private void prts$failClosedSectionRemoveBlockEntity(BlockPos pos, CallbackInfo ci) {
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.isSectionScoped() && pos != null) {
            throw scope.failClosedSectionEscape(pos);
        }
    }

    @Inject(
        method = "getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At("HEAD"))
    private void prts$failClosedSectionMutatingGetBlockEntity(
            BlockPos pos, LevelChunk.EntityCreationType creationType,
            CallbackInfoReturnable<BlockEntity> cir) {
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null && scope.isSectionScoped() && pos != null) {
            LevelChunk self = (LevelChunk) (Object) this;
            BlockEntity existing = self.getBlockEntities().get(pos);
            boolean wouldMutate = (existing != null && existing.isRemoved())
                || (existing == null && (creationType == LevelChunk.EntityCreationType.IMMEDIATE
                    || ((Object) self instanceof ModWaveScope.PendingBeAccess access
                        && access.prts$hasPendingBlockEntity(pos))));
            if (wouldMutate) {
                throw scope.failClosedSectionEscape(pos);
            }
        }
    }
}
