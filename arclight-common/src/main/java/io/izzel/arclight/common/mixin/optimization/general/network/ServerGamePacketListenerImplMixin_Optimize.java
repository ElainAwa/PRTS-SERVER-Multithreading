package io.izzel.arclight.common.mixin.optimization.general.network;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin_Optimize {

    @Shadow public ServerPlayer player;

    @Shadow public abstract void teleport(double x, double y, double z, float yaw, float pitch);

    @Inject(method = "handleMovePlayer", cancellable = true, at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void prts$holdMoveIntoUnloadedChunk(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast() || !packet.hasPosition()) {
            return;
        }
        double tx = packet.getX(this.player.getX());
        double tz = packet.getZ(this.player.getZ());
        int toCx = Mth.floor(tx) >> 4;
        int toCz = Mth.floor(tz) >> 4;
        if (toCx == (this.player.getBlockX() >> 4) && toCz == (this.player.getBlockZ() >> 4)) {
            return;
        }
        if (this.player.serverLevel().getChunkSource().getChunkNow(toCx, toCz) == null) {
            double dx = tx - this.player.getX();
            double dz = tz - this.player.getZ();
            if (dx * dx + dz * dz > 4.0D) {
                this.teleport(this.player.getX(), this.player.getY(), this.player.getZ(),
                    this.player.getYRot(), this.player.getXRot());
            }
            ci.cancel();
        }
    }

    @Redirect(method = "handleMovePlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerChunkCache;move(Lnet/minecraft/server/level/ServerPlayer;)V"))
    private void arclight$markTrackerDirty(ServerChunkCache instance, ServerPlayer player, ServerboundMovePlayerPacket packet) {
        if (!packet.hasPosition()) {
            // Skip ChunkMap.move scan on pure-rotation packets when the player stayed in the same section.
            SectionPos last = player.getLastSectionPos();
            if (last != null && (player.getBlockX() >> 4) == last.x()
                && (player.getBlockY() >> 4) == last.y()
                && (player.getBlockZ() >> 4) == last.z()) {
                return;
            }
            var old = ((ServerPlayerBridge) this.player).bridge$isTrackerDirty();
            instance.move(player);
            ((ServerPlayerBridge) this.player).bridge$setTrackerDirty(old);
        } else {
            instance.move(player);
        }
    }
}
