package io.izzel.arclight.neoforge.mixin.neoforge;

import io.izzel.arclight.common.mod.util.ArclightCaptures;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(EventHooks.class)
public abstract class EventHooksMixin {
    @Inject(method = "onBlockPlace", remap = false, at = @At("HEAD"))
    private static void arclight$captureDirection(Entity entity, BlockSnapshot blockSnapshot, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        ArclightCaptures.capturePlaceEventDirection(direction);
    }

    @Inject(method = "onMultiBlockPlace", remap = false, at = @At("HEAD"))
    private static void arclight$captureDirection(Entity entity, List<BlockSnapshot> blockSnapshots, Direction direction, CallbackInfoReturnable<Boolean> cir) {
        ArclightCaptures.capturePlaceEventDirection(direction);
    }

    // Route NeoForge PlayerTickEvent.Pre/Post from player-region workers synchronously to the
    // parked server thread when mod listeners exist, or skip event allocation when zero listen.
    @Inject(method = "firePlayerTickPre", remap = false, at = @At("HEAD"), cancellable = true)
    private static void prts$routeWorkerPlayerTickPre(net.minecraft.world.entity.player.Player player,
                                                      org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (!io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()) {
            return;
        }
        if (io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.hasNeoForgePlayerTickPreListeners()) {
            io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.dispatchWorkerPlayerPre(player);
            if (!io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isBatchedHostPlayerEventsActive()
                && io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.hasHostPlayerPreListeners()) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.callOnHost(() -> {
                    io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.dispatchHostPlayerPre(player);
                    return null;
                });
            }
        }
        ci.cancel();
    }

    @Inject(method = "firePlayerTickPost", remap = false, at = @At("HEAD"), cancellable = true)
    private static void prts$routeWorkerPlayerTickPost(net.minecraft.world.entity.player.Player player,
                                                       org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (!io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()) {
            return;
        }
        if (io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.hasNeoForgePlayerTickPostListeners()) {
            io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.dispatchWorkerPlayerPost(player);
            if (io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.hasHostPlayerPostListeners()) {
                if (io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isBatchedHostPlayerEventsActive()) {
                    io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                        .recordDeferredHostPlayerPost(player);
                } else {
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.callOnHost(() -> {
                        io.izzel.arclight.neoforge.prts.kernel.EntityTickEventPartitioner.dispatchHostPlayerPost(player);
                        return null;
                    });
                }
            }
        }
        ci.cancel();
    }

    // Skip EventBus lock and event allocation on hot fluid/mob-despawn paths when zero NeoForge
    // mods listen to these events, preserving full event dispatch whenever any listener exists.
    @Inject(method = "canCreateFluidSource", remap = false, at = @At("HEAD"), cancellable = true)
    private static void prts$skipEmptyCreateFluidSource(net.minecraft.world.level.Level level,
                                                        net.minecraft.core.BlockPos pos,
                                                        net.minecraft.world.level.block.state.BlockState state,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (!io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.hasCreateFluidSourceListeners()) {
            cir.setReturnValue(state.getFluidState().canConvertToSource(level, pos));
        }
    }

    @Inject(method = "checkMobDespawn", remap = false, at = @At("HEAD"), cancellable = true)
    private static void prts$skipEmptyMobDespawn(net.minecraft.world.entity.Mob entity,
                                                 CallbackInfoReturnable<Boolean> cir) {
        if (!io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime.hasMobDespawnListeners()) {
            cir.setReturnValue(false);
        }
    }
}
