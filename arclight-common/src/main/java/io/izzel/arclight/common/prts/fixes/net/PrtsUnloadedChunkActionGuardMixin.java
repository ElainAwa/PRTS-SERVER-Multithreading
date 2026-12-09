/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Prevents client block-break packets and ongoing break ticks targeting chunks still generating
 * asynchronously from triggering synchronous main-thread blocking chunk loads. */
@Mixin(ServerPlayerGameMode.class)
public abstract class PrtsUnloadedChunkActionGuardMixin
        implements io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.GameModeBridge {

    @Shadow
    protected ServerLevel level;

    @Shadow
    private boolean isDestroyingBlock;

    @Shadow
    private BlockPos destroyPos;

    @Shadow
    private boolean hasDelayedDestroy;

    @Shadow
    private BlockPos delayedDestroyPos;

    @Override
    public boolean prts$isDestroyingOrDelayed() {
        return this.isDestroyingBlock || this.hasDelayedDestroy;
    }

    @Override
    public boolean prts$hasDelayedDestroy() {
        return this.hasDelayedDestroy;
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void prts$skipBreakInUnloadedChunk(BlockPos pos,
                                               ServerboundPlayerActionPacket.Action action,
                                               Direction face, int maxBuildHeight, int sequence,
                                               CallbackInfo ci) {
        if (KernelSettings.entityOrChunkParallelFast() && pos != null) {
            net.minecraft.server.level.ChunkHolder holder =
                ((io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor) this.level.getChunkSource().chunkMap)
                    .prts$visibleChunk(net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
            if (holder == null || (holder.getTickingChunk() == null
                && holder.getChunkIfPresentUnchecked(net.minecraft.world.level.chunk.status.ChunkStatus.FULL) == null)) {
                ci.cancel();
            }
        }
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void prts$skipTickInUnloadedChunk(CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        if (this.hasDelayedDestroy && this.delayedDestroyPos != null
            && this.level.getChunkSource().getChunkNow(
                this.delayedDestroyPos.getX() >> 4, this.delayedDestroyPos.getZ() >> 4) == null) {
            ci.cancel();
            return;
        }
        if (this.isDestroyingBlock && this.destroyPos != null
            && this.level.getChunkSource().getChunkNow(
                this.destroyPos.getX() >> 4, this.destroyPos.getZ() >> 4) == null) {
            ci.cancel();
        }
    }
}
