/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Permits batched ServerboundMovePlayerPackets to run on player-region workers and flushes
 * pending moves before position-sensitive non-move packets execute on the server thread, preserving
 * per-connection ordering without breaking parallel move batches on arm swings or keepalives. */
@Mixin(PacketUtils.class)
public abstract class PrtsPacketUtilsParallelMixin {

    @Inject(method = "ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V",
        at = @At("HEAD"), cancellable = true)
    private static <T extends PacketListener> void prts$allowPlayerWorkerAndOrderFlush(
            Packet<T> packet, T listener, BlockableEventLoop<?> executor, CallbackInfo ci) {
        if (packet instanceof ServerboundMovePlayerPacket) {
            if (PlayerRegionParallelRuntime.isWorkerActive()) {
                ci.cancel();
            }
            return;
        }
        if (packet instanceof ServerboundKeepAlivePacket
            || packet instanceof ServerboundPongPacket
            || packet instanceof ServerboundPlayerInputPacket) {
            return;
        }
        if (packet instanceof ServerboundSwingPacket
            && org.bukkit.event.player.PlayerAnimationEvent.getHandlerList().getRegisteredListeners().length == 0) {
            return;
        }
        if (listener instanceof ServerGamePacketListenerImpl sgpl && executor.isSameThread()) {
            PlayerRegionParallelRuntime.flushForNonMovePacket(sgpl);
        }
    }
}
