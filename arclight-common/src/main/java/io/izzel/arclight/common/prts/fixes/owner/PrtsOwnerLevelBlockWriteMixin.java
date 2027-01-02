/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Routes entity-initiated block mutations synchronously to the parked server thread, escalates
 * out-of-island or block-entity mutations raised inside parallel tick/BE waves to the parked host,
 * and serves owned-component BlockEntity lookups lock-free for parallel device transfer waves. */
@Mixin(Level.class)
public abstract class PrtsOwnerLevelBlockWriteMixin {

    @Unique
    private static final Set<BlockState> PRTS$EMPTY_BE_STATES = ConcurrentHashMap.newKeySet();

    @Shadow
    @Final
    private Thread thread;

    @WrapMethod(method = "getProfiler()Lnet/minecraft/util/profiling/ProfilerFiller;")
    private ProfilerFiller prts$workerInactiveProfiler(Operation<ProfilerFiller> original) {
        return OwnerBodyMarker.active() ? InactiveProfiler.INSTANCE : original.call();
    }

    // Wrap outside PrtsLevelStructureGrowCaptureMixin so entity-worker and cross-island writes
    // escalate to the host thread before WorldWriteGuard evaluates section/thread ownership.
    @WrapMethod(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z")
    private boolean prts$gateWorkerSetBlock(BlockPos pos, BlockState state, int flags,
                                            int recursionLeft, Operation<Boolean> original) {
        if (!((Object) this instanceof ServerLevel)) {
            return original.call(pos, state, flags, recursionLeft);
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            Level self = (Level) (Object) this;
            if (modScope.isSectionScoped()) {
                // Never mutate LevelChunk synchronously (neither on this worker nor via host
                // escalation) while sibling 3D Y-section shards are running on the same chunk.
                // Fail closed without mutating the chunk and disable 3D splitting for the next tick.
                if (modScope.matchesLevel(self)) {
                    throw modScope.failClosedSectionEscape(pos);
                }
                BlockPos immutable = pos.immutable();
                modScope.deferPostAction(() -> self.setBlock(immutable, state, flags, recursionLeft));
                return true;
            }
            if (!modScope.tryAuthorizeWrite(self, pos)) {
                if (modScope.matchesLevel(self)) {
                    throw modScope.failClosedCrossIslandWrite(pos);
                }
                BlockPos immutable = pos.immutable();
                modScope.deferPostAction(() -> self.setBlock(immutable, state, flags, recursionLeft));
                return true;
            }
            boolean capturingSnapshots = self instanceof WorldBridge wb && wb.bridge$forge$captureBlockSnapshots();
            BlockState existing = self.isOutsideBuildHeight(pos) ? null : self.getBlockState(pos);
            boolean blockEntityTransition = (state.hasBlockEntity() || (existing != null && existing.hasBlockEntity()))
                && (existing == null || existing.getBlock() != state.getBlock());
            if (!capturingSnapshots && !blockEntityTransition) {
                return original.call(pos, state, flags, recursionLeft);
            }
            if (!OwnerHostEventDispatch.active()) {
                return original.call(pos, state, flags, recursionLeft);
            }
            BlockPos immutable = pos.immutable();
            return Boolean.TRUE.equals(
                OwnerHostEventDispatch.callOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
        }
        if (!OwnerHostEventDispatch.active()) {
            return original.call(pos, state, flags, recursionLeft);
        }
        if (OwnerWorkerSideEffects.active()) {
            Level self = (Level) (Object) this;
            BlockPos immutable = pos.immutable();
            return Boolean.TRUE.equals(
                OwnerWorkerSideEffects.runOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
        }
        if (TickParallelRuntime.active()) {
            Level self = (Level) (Object) this;
            BlockState existing = self.isOutsideBuildHeight(pos) ? null : self.getBlockState(pos);
            boolean blockEntityTransition = (state.hasBlockEntity() || (existing != null && existing.hasBlockEntity()))
                && (existing == null || existing.getBlock() != state.getBlock());
            boolean escalate = !TickParallelRuntime.ownsChunkForWrite(self, pos)
                || (self instanceof WorldBridge wb && wb.bridge$forge$captureBlockSnapshots())
                || blockEntityTransition;
            if (escalate) {
                TickParallelRuntime.noteHostEscalation();
                BlockPos immutable = pos.immutable();
                return Boolean.TRUE.equals(
                    OwnerHostEventDispatch.callOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
            }
            return original.call(pos, state, flags, recursionLeft);
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            Level self = (Level) (Object) this;
            boolean sameBeBlock = !self.isOutsideBuildHeight(pos)
                && self.getBlockState(pos).getBlock() == state.getBlock();
            boolean escalate = !beScope.exclusivelyOwnsChunk(self, pos)
                || (self instanceof WorldBridge wb && wb.bridge$forge$captureBlockSnapshots())
                || !sameBeBlock;
            if (escalate) {
                BlockPos immutable = pos.immutable();
                return Boolean.TRUE.equals(
                    OwnerHostEventDispatch.callOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
            }
        }
        return original.call(pos, state, flags, recursionLeft);
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerDestroyBlock(BlockPos pos, boolean dropBlock, Entity entity,
                                             int recursionLeft,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ServerLevel)) {
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            Level self = (Level) (Object) this;
            if (modScope.isSectionScoped()) {
                if (modScope.matchesLevel(self)) {
                    throw modScope.failClosedSectionEscape(pos);
                }
                BlockPos immutable = pos.immutable();
                modScope.deferPostAction(() -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft));
                cir.setReturnValue(true);
                return;
            }
            if (modScope.tryAuthorizeWrite(self, pos)) {
                return;
            }
            if (modScope.matchesLevel(self)) {
                throw modScope.failClosedCrossIslandWrite(pos);
            }
            BlockPos immutable = pos.immutable();
            modScope.deferPostAction(() -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft));
            cir.setReturnValue(true);
            return;
        }
        if (!OwnerHostEventDispatch.active()) {
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            Level self = (Level) (Object) this;
            BlockPos immutable = pos.immutable();
            boolean destroyed = Boolean.TRUE.equals(
                OwnerWorkerSideEffects.runOnHost(
                    () -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft)));
            cir.setReturnValue(destroyed);
            return;
        }
        if (TickParallelRuntime.active()) {
            Level self = (Level) (Object) this;
            boolean escalate = !TickParallelRuntime.ownsChunkForWrite(self, pos)
                || (!self.isOutsideBuildHeight(pos) && self.getBlockState(pos).hasBlockEntity());
            if (escalate) {
                TickParallelRuntime.noteHostEscalation();
                BlockPos immutable = pos.immutable();
                boolean destroyed = Boolean.TRUE.equals(
                    OwnerHostEventDispatch.callOnHost(
                        () -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft)));
                cir.setReturnValue(destroyed);
            }
            return;
        }
        if (BlockEntityParallelRuntime.active()) {
            Level self = (Level) (Object) this;
            BlockPos immutable = pos.immutable();
            boolean destroyed = Boolean.TRUE.equals(
                OwnerHostEventDispatch.callOnHost(
                    () -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft)));
            cir.setReturnValue(destroyed);
        }
    }

    // Route worker getBlockEntity lookups safely off main thread: BE workers read already-materialized
    // component containers lock-free, non-BE positions short-circuit, and remaining reads cross to host.
    @Inject(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerGetBlockEntity(BlockPos pos, CallbackInfoReturnable<BlockEntity> cir) {
        if (!((Object) this instanceof ServerLevel)) {
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            Level self = (Level) (Object) this;
            if (self.isOutsideBuildHeight(pos)) {
                cir.setReturnValue(null);
                return;
            }
            net.minecraft.world.level.chunk.LevelChunk chunk = ((ServerLevel) self).getChunkSource()
                .getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                cir.setReturnValue(null);
                return;
            }
            BlockEntity existing = chunk.getBlockEntities().get(pos);
            if (existing != null) {
                cir.setReturnValue(existing);
                return;
            }
            BlockState state = chunk.getBlockState(pos);
            if (!state.hasBlockEntity()) {
                cir.setReturnValue(null);
                return;
            }
            boolean hasPendingNbt = chunk.getBlockEntityNbt(pos) != null;
            if (!hasPendingNbt && PRTS$EMPTY_BE_STATES.contains(state)) {
                cir.setReturnValue(null);
                return;
            }
            BlockPos immutable = pos.immutable();
            if (hasPendingNbt) {
                modScope.deferWorldSyncAction(() -> self.getBlockEntity(immutable));
                throw io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .ColdChunkPendingSignal.INSTANCE;
            }
            modScope.deferWorldSyncAction(() -> {
                BlockEntity be = self.getBlockEntity(immutable);
                if (be == null && self.getBlockState(immutable) == state
                        && PRTS$EMPTY_BE_STATES.size() < 4096) {
                    PRTS$EMPTY_BE_STATES.add(state);
                }
            });
            cir.setReturnValue(null);
            return;
        }
        boolean entityWorker = OwnerWorkerSideEffects.active();
        boolean tickWorker = !entityWorker && TickParallelRuntime.active();
        boolean beWorker = !entityWorker && !tickWorker && BlockEntityParallelRuntime.active();
        if (!entityWorker && !tickWorker && !beWorker) {
            if (io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread()
                && Thread.currentThread() != this.thread) {
                Level self = (Level) (Object) this;
                if (self.isOutsideBuildHeight(pos)) {
                    cir.setReturnValue(null);
                } else {
                    cir.setReturnValue(self.getChunkAt(pos).getBlockEntity(
                        pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.IMMEDIATE));
                }
            }
            return;
        }
        Level self = (Level) (Object) this;
        if (self.isOutsideBuildHeight(pos)) {
            cir.setReturnValue(null);
            return;
        }
        if (beWorker) {
            BlockEntity local = BlockEntityParallelRuntime.readComponentBlockEntity(self, pos);
            if (local != null) {
                cir.setReturnValue(local);
                return;
            }
        }
        net.minecraft.world.level.chunk.LevelChunk chunk = ((ServerLevel) self).getChunkSource()
            .getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            cir.setReturnValue(null);
            return;
        }
        BlockEntity existing = chunk.getBlockEntities().get(pos);
        if (existing != null) {
            cir.setReturnValue(existing);
            return;
        }
        BlockState state = chunk.getBlockState(pos);
        if (!state.hasBlockEntity()) {
            cir.setReturnValue(null);
            return;
        }
        boolean hasPendingNbt = chunk.getBlockEntityNbt(pos) != null;
        if (!hasPendingNbt && PRTS$EMPTY_BE_STATES.contains(state)) {
            cir.setReturnValue(null);
            return;
        }
        if (!OwnerHostEventDispatch.active()) {
            return;
        }
        BlockPos immutable = pos.immutable();
        Supplier<BlockEntity> hostLookup = () -> {
            BlockEntity be = self.getBlockEntity(immutable);
            if (be == null && !hasPendingNbt && self.getBlockState(immutable) == state
                    && PRTS$EMPTY_BE_STATES.size() < 4096) {
                PRTS$EMPTY_BE_STATES.add(state);
            }
            return be;
        };
        BlockEntity resolved;
        if (entityWorker) {
            resolved = OwnerWorkerSideEffects.runOnHost(hostLookup);
        } else if (tickWorker) {
            TickParallelRuntime.noteHostEscalation();
            resolved = OwnerHostEventDispatch.callOnHost(hostLookup);
        } else {
            resolved = OwnerHostEventDispatch.callOnHost(hostLookup);
        }
        cir.setReturnValue(resolved);
    }
}
