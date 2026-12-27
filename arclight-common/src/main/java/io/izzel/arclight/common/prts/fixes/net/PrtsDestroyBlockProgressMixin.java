/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Restricts ServerLevel.destroyBlockProgress player iteration to the local spatial tracker cells
 * around the broken block while preserving Arclight's CraftPlayer.canSee vanish filter and exact
 * 32-block broadcast radius, and defers worker-thread progress packets to post-wave host flush. */
@Mixin(ServerLevel.class)
public abstract class PrtsDestroyBlockProgressMixin {

    @Shadow
    public abstract ServerChunkCache getChunkSource();

    @Inject(method = "destroyBlockProgress(ILnet/minecraft/core/BlockPos;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerDestroyBlockProgress(int breakerId, BlockPos pos, int progress,
                                                      CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isWorkerActive()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        BlockPos immutable = pos == null ? null : pos.immutable();
        if (OwnerWorkerSideEffects.deferBroadcast(() -> self.destroyBlockProgress(breakerId, immutable, progress))) {
            ci.cancel();
        }
    }

    @WrapOperation(method = "destroyBlockProgress(ILnet/minecraft/core/BlockPos;I)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
    private List<ServerPlayer> prts$nearPlayersForBlockProgress(PlayerList playerList,
                                                                Operation<List<ServerPlayer>> original,
                                                                @Local(argsOnly = true) BlockPos pos) {
        if (KernelSettings.entityOrChunkParallelFast()
            && (Object) this.getChunkSource().chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
            return bridge.prts$trackerGrid().collectNearPlayersAt(pos.getX(), pos.getZ());
        }
        return original.call(playerList);
    }
}
