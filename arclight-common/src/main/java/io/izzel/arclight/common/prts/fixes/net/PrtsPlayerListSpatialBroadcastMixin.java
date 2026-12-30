/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.List;

/** Replaces the O(allPlayers) scan in PlayerList.broadcast with O(local) 128-block spatial grid
 * lookups when the server has many online players and the broadcast radius is local (<= 256). */
@Mixin(PlayerList.class)
public abstract class PrtsPlayerListSpatialBroadcastMixin
        implements SaveParallelRuntime.SinglePlayerSaveBridge {

    @Shadow
    @Final
    private MinecraftServer server;

    @Shadow
    protected abstract void save(ServerPlayer player);

    @Override
    public void prts$saveSinglePlayer(Object serverPlayer) {
        if (serverPlayer instanceof ServerPlayer sp
                && sp.connection != null && !sp.hasDisconnected()) {
            SaveParallelRuntime.runWithAsyncPlayerSave(sp.getUUID(), () -> this.save(sp));
        }
    }

    @Inject(method = "saveAll()V", at = @At("HEAD"))
    private void prts$drainAsyncPlayerIoBeforeSaveAll(CallbackInfo ci) {
        SaveParallelRuntime.awaitAllPlayerIo();
    }

    @Inject(method = "remove(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"))
    private void prts$drainAsyncPlayerIoBeforeDisconnect(ServerPlayer player, CallbackInfo ci) {
        if (player != null) {
            SaveParallelRuntime.awaitPlayerIo(player.getUUID());
        }
    }

    @Shadow
    @Final
    private List<ServerPlayer> players;

    @Inject(method = "broadcast(Lnet/minecraft/world/entity/player/Player;DDDDLnet/minecraft/resources/ResourceKey;Lnet/minecraft/network/protocol/Packet;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$spatialBroadcast(@Nullable Player except, double x, double y, double z,
                                       double radius, ResourceKey<Level> dimension,
                                       Packet<?> packet, CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast() || this.players.size() <= 32
            || radius <= 0.0D || radius > 256.0D) {
            return;
        }
        ServerLevel level = this.server.getLevel(dimension);
        if (level == null || !((Object) level.getChunkSource().chunkMap
            instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge)) {
            return;
        }
        if (io.izzel.arclight.common.prts.support.PrtsSableBridge.isInSubLevelBounds(
            level, Mth.floor(x) >> 4, Mth.floor(z) >> 4)) {
            return;
        }
        double radiusSq = radius * radius;
        bridge.prts$trackerGrid().forEachNearPlayerAt(
            Mth.floor(x), Mth.floor(z), (int) Math.ceil(radius), player -> {
                if (player == except || player.level().dimension() != dimension) {
                    return;
                }
                double dx = x - player.getX();
                double dy = y - player.getY();
                double dz = z - player.getZ();
                if (dx * dx + dy * dy + dz * dz < radiusSq) {
                    player.connection.send(packet);
                }
            });
        ci.cancel();
    }
}
