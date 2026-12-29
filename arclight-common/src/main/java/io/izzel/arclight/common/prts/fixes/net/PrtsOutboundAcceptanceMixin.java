/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import io.izzel.arclight.common.prts.kernel.net.OutboundAcceptance;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicBoolean;

/** Acceptance at the two real write calls inside doSendPacket, plus per-tick coalesced Netty
 * flush for high-frequency play-phase entity/block broadcast packets when entityParallel is on. */
@Mixin(Connection.class)
public abstract class PrtsOutboundAcceptanceMixin implements PlayerRegionParallelRuntime.CoalescedFlushBridge {

    @Unique
    private final AtomicBoolean prts$flushDirty = new AtomicBoolean();

    @Override
    public boolean prts$consumeFlushDirty() {
        return this.prts$flushDirty.getAndSet(false);
    }

    @Unique
    private static boolean prts$isCoalesceableBroadcast(Object message) {
        return message instanceof ClientboundMoveEntityPacket
            || message instanceof ClientboundRotateHeadPacket
            || message instanceof ClientboundSetEntityDataPacket
            || message instanceof ClientboundSetEntityMotionPacket
            || message instanceof ClientboundTeleportEntityPacket
            || message instanceof ClientboundAnimatePacket
            || message instanceof ClientboundBlockUpdatePacket
            || message instanceof ClientboundSectionBlocksUpdatePacket
            || message instanceof ClientboundBlockDestructionPacket
            || message instanceof ClientboundSoundPacket
            || message instanceof ClientboundSoundEntityPacket;
    }

    @WrapOperation(method = "doSendPacket",
        at = @At(value = "INVOKE", remap = false, target =
            "Lio/netty/channel/Channel;write(Ljava/lang/Object;)Lio/netty/channel/ChannelFuture;"))
    private ChannelFuture prts$write(Channel instance, Object message, Operation<ChannelFuture> original) {
        return prts$accept(instance, message, false, original);
    }

    @WrapOperation(method = "doSendPacket",
        at = @At(value = "INVOKE", remap = false, target =
            "Lio/netty/channel/Channel;writeAndFlush(Ljava/lang/Object;)Lio/netty/channel/ChannelFuture;"))
    private ChannelFuture prts$writeAndFlush(Channel instance, Object message, Operation<ChannelFuture> original) {
        if (!OutboundAcceptance.enabled() && KernelSettings.entityParallelFast()
            && prts$isCoalesceableBroadcast(message)
            && instance != null && instance.isActive()) {
            if (!this.prts$flushDirty.get()) {
                this.prts$flushDirty.set(true);
            }
            return instance.write(message);
        }
        if (this.prts$flushDirty.get()) {
            this.prts$flushDirty.set(false);
        }
        return prts$accept(instance, message, true, original);
    }

    private ChannelFuture prts$accept(Channel instance, Object message, boolean flush,
                                      Operation<ChannelFuture> original) {
        if (!(message instanceof Packet<?> packet) || !OutboundAcceptance.enabled()) {
            return original.call(instance, message);
        }
        Connection connection = (Connection) (Object) this;
        PacketListener listener = connection.getPacketListener();
        if (!connection.isConnected() || connection.getSending() != PacketFlow.CLIENTBOUND
            || listener == null
            || !OutboundAcceptance.isPlayPhase(listener.getClass().getName())) {
            return original.call(instance, message);
        }
        OutboundAcceptance state = OutboundAcceptance.of(connection, instance);
        ChannelPromise placeholder = instance.newPromise();
        OutboundAcceptance.Result result = state.offer(packet, flush, placeholder);
        if (result == OutboundAcceptance.Result.FORWARD) {
            return original.call(instance, message);
        }
        if (result == OutboundAcceptance.Result.ACCEPT_DEFERRED) {
            return placeholder;
        }
        return instance.newFailedFuture(new IllegalStateException("outbound-reject"));
    }

    @Inject(method = "flushChannel", at = @At("HEAD"))
    private void prts$flushQueued(CallbackInfo ci) {
        this.prts$flushDirty.lazySet(false);
        OutboundAcceptance.flushQueued(this);
    }

    @Inject(method = "disconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
    private void prts$dropOnDisconnect(DisconnectionDetails details, CallbackInfo ci) {
        this.prts$flushDirty.lazySet(false);
        OutboundAcceptance.drop(this);
    }

    @Inject(method = "channelInactive", at = @At("HEAD"))
    private void prts$dropOnInactive(CallbackInfo ci) {
        this.prts$flushDirty.lazySet(false);
        OutboundAcceptance.drop(this);
    }

    @Inject(method = "handleDisconnection", at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerDisconnection(CallbackInfo ci) {
        if (io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()) {
            ci.cancel();
        }
    }
}
