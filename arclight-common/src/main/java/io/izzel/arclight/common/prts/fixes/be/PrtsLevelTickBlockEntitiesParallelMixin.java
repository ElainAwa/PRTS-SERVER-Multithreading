/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Dispatches eligible ServerLevel block entity tickers through BlockEntityParallelRuntime while
 * preserving fresh-BE loading, pending-ticker draining, and COMPAT_MAIN ordering for unknown mods. */
@Mixin(Level.class)
public abstract class PrtsLevelTickBlockEntitiesParallelMixin {

    @Shadow
    @Final
    protected List<TickingBlockEntity> blockEntityTickers;

    @WrapMethod(method = "addBlockEntityTicker(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V")
    private void prts$guardBlockEntityTickerAdded(TickingBlockEntity ticker, Operation<Void> original) {
        if ((Object) this instanceof ServerLevel serverLevel) {
            if (ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> serverLevel.addBlockEntityTicker(ticker))) {
                return;
            }
            BlockEntityParallelRuntime.notifyTickerAdded(serverLevel);
        }
        original.call(ticker);
    }

    @WrapOperation(method = "tickBlockEntities()V", at = @At(value = "INVOKE",
        target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<TickingBlockEntity> prts$runBlockEntitiesParallel(
            List<TickingBlockEntity> list, Operation<Iterator<TickingBlockEntity>> original) {
        if ((Object) this instanceof ServerLevel serverLevel
            && list == this.blockEntityTickers
            && BlockEntityParallelRuntime.runTickBlockEntities(serverLevel, this.blockEntityTickers,
                serverLevel.tickRateManager().runsNormally())) {
            return Collections.emptyIterator();
        }
        return original.call(list);
    }

    @Inject(method = "updateNeighbourForOutputSignal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferParallelComparatorUpdate(BlockPos pos, Block block, CallbackInfo ci) {
        BlockEntityParallelRuntime.Scope scope = BlockEntityParallelRuntime.current();
        if (scope != null) {
            Level self = (Level) (Object) this;
            if (BlockEntityParallelRuntime.hasOutputSignalListener(self, pos)) {
                scope.deferComparatorUpdate(self, pos, block);
            }
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            Level self = (Level) (Object) this;
            if (BlockEntityParallelRuntime.hasOutputSignalListener(self, pos)) {
                modScope.deferComparatorUpdate(self, pos, block);
            }
            ci.cancel();
        }
    }

    // Vanilla checks hasChunkAt for the 1-block neighbor but omits it on the 2-block comparator
    // probe across a solid conductor, which otherwise synchronously loads/generates cold chunks.
    @WrapOperation(method = "updateNeighbourForOutputSignal(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            ordinal = 1))
    private BlockState prts$skipColdChunkOutputSignal(Level self, BlockPos pos, Operation<BlockState> original) {
        if (self instanceof ServerLevel && !self.hasChunkAt(pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return original.call(self, pos);
    }
}
