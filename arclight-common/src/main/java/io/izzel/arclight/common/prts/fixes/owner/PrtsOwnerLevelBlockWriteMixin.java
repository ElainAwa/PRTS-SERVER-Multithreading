/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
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

/** Routes entity-initiated block mutations (such as sheep grazing, villager farming, enderman
 * placement, snow-golem trails, or falling blocks landing) synchronously to the parked server
 * thread while running inside an owner worker body, keeping chunk sections and lighting strictly
 * single-writer until chunk/light ownership moves to the kernel. */
@Mixin(Level.class)
public abstract class PrtsOwnerLevelBlockWriteMixin {

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerSetBlock(BlockPos pos, BlockState state, int flags,
                                         int recursionLeft,
                                         CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active() || !((Object) this instanceof ServerLevel)) {
            return;
        }
        Level self = (Level) (Object) this;
        BlockPos immutable = pos.immutable();
        boolean changed = Boolean.TRUE.equals(
            OwnerWorkerSideEffects.runOnHost(() -> self.setBlock(immutable, state, flags, recursionLeft)));
        cir.setReturnValue(changed);
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerDestroyBlock(BlockPos pos, boolean dropBlock, Entity entity,
                                             int recursionLeft,
                                             CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active() || !((Object) this instanceof ServerLevel)) {
            return;
        }
        Level self = (Level) (Object) this;
        BlockPos immutable = pos.immutable();
        boolean destroyed = Boolean.TRUE.equals(
            OwnerWorkerSideEffects.runOnHost(
                () -> self.destroyBlock(immutable, dropBlock, entity, recursionLeft)));
        cir.setReturnValue(destroyed);
    }

    // Route worker getBlockEntity lookups onto the parked server thread so vanilla's main-thread
    // guard does not return null to mobs (bees, villagers, allays); non-BE positions short-circuit
    // lock-free before crossing to the host.
    @Inject(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerGetBlockEntity(BlockPos pos, CallbackInfoReturnable<BlockEntity> cir) {
        if (!OwnerWorkerSideEffects.active() || !((Object) this instanceof ServerLevel)) {
            return;
        }
        Level self = (Level) (Object) this;
        if (self.isOutsideBuildHeight(pos) || !self.getBlockState(pos).hasBlockEntity()) {
            cir.setReturnValue(null);
            return;
        }
        BlockPos immutable = pos.immutable();
        cir.setReturnValue(OwnerWorkerSideEffects.runOnHost(() -> self.getBlockEntity(immutable)));
    }
}
