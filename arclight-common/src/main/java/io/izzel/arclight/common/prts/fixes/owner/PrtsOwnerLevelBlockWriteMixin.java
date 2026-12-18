/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes entity-initiated block mutations synchronously to the parked server thread, escalates
 * out-of-island or block-entity mutations raised inside parallel tick/BE waves to the parked host,
 * and serves owned-component BlockEntity lookups lock-free for parallel device transfer waves. */
@Mixin(Level.class)
public abstract class PrtsOwnerLevelBlockWriteMixin {

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerSetBlock(BlockPos pos, BlockState state, int flags,
                                         int recursionLeft,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ServerLevel) || !OwnerHostEventDispatch.active()) {
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            Level self = (Level) (Object) this;
            BlockPos immutable = pos.immutable();
            boolean changed = Boolean.TRUE.equals(
                OwnerWorkerSideEffects.runOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
            cir.setReturnValue(changed);
            return;
        }
        if (TickParallelRuntime.active()) {
            Level self = (Level) (Object) this;
            boolean escalate = !TickParallelRuntime.ownsChunkForWrite(self, pos)
                || state.hasBlockEntity()
                || (!self.isOutsideBuildHeight(pos) && self.getBlockState(pos).hasBlockEntity());
            if (escalate) {
                TickParallelRuntime.noteHostEscalation();
                BlockPos immutable = pos.immutable();
                boolean changed = Boolean.TRUE.equals(
                    OwnerHostEventDispatch.callOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
                cir.setReturnValue(changed);
            }
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            Level self = (Level) (Object) this;
            boolean sameBeBlock = !self.isOutsideBuildHeight(pos)
                && self.getBlockState(pos).getBlock() == state.getBlock();
            boolean escalate = !beScope.exclusivelyOwnsChunk(self, pos) || !sameBeBlock;
            if (escalate) {
                BlockPos immutable = pos.immutable();
                boolean changed = Boolean.TRUE.equals(
                    OwnerHostEventDispatch.callOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
                cir.setReturnValue(changed);
            }
        }
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerDestroyBlock(BlockPos pos, boolean dropBlock, Entity entity,
                                             int recursionLeft,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ServerLevel) || !OwnerHostEventDispatch.active()) {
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
        boolean entityWorker = OwnerWorkerSideEffects.active();
        boolean tickWorker = !entityWorker && TickParallelRuntime.active();
        boolean beWorker = !entityWorker && !tickWorker && BlockEntityParallelRuntime.active();
        if (!entityWorker && !tickWorker && !beWorker) {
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
        if (!self.getBlockState(pos).hasBlockEntity()) {
            cir.setReturnValue(null);
            return;
        }
        if (!OwnerHostEventDispatch.active()) {
            return;
        }
        BlockPos immutable = pos.immutable();
        if (entityWorker) {
            cir.setReturnValue(OwnerWorkerSideEffects.runOnHost(() -> self.getBlockEntity(immutable)));
        } else if (tickWorker) {
            TickParallelRuntime.noteHostEscalation();
            cir.setReturnValue(OwnerHostEventDispatch.callOnHost(() -> self.getBlockEntity(immutable)));
        } else {
            cir.setReturnValue(OwnerHostEventDispatch.callOnHost(() -> self.getBlockEntity(immutable)));
        }
    }
}
