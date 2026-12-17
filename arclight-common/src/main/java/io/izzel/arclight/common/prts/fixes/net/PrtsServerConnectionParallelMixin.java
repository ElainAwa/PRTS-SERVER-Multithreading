/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import com.google.common.util.concurrent.ThreadFactoryBuilder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import io.netty.channel.epoll.EpollEventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerConnectionListener;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/** Dispatches healthy in-play Connection.tick() waves in parallel across spatially disjoint player
 * regions while preserving exact vanilla disconnect, error-reporting, and Netty lock semantics. */
@Mixin(ServerConnectionListener.class)
public abstract class PrtsServerConnectionParallelMixin {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private MinecraftServer server;

    @Shadow
    @Final
    private List<Connection> connections;

    @Shadow
    @Final
    public static Supplier<NioEventLoopGroup> SERVER_EVENT_GROUP;

    @Shadow
    @Final
    public static Supplier<EpollEventLoopGroup> SERVER_EPOLL_EVENT_GROUP;

    @Unique
    private static final Object PRTS_EVENT_GROUP_LOCK = new Object();

    @Unique
    private static volatile EpollEventLoopGroup prts$epollGroup;

    @Unique
    private static volatile NioEventLoopGroup prts$nioGroup;

    @WrapOperation(method = "startTcpServerListener",
        at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"))
    private Object prts$capNettyEventLoopGroup(Supplier<?> supplier, Operation<Object> original) {
        if (!KernelSettings.enabled() || System.getProperty("io.netty.eventLoopThreads") != null) {
            return original.call(supplier);
        }
        int capped = Math.max(4, Math.min(16, Runtime.getRuntime().availableProcessors() / 2));
        ThreadGroup serverGroup = Thread.currentThread().getThreadGroup();
        if (supplier == SERVER_EPOLL_EVENT_GROUP) {
            EpollEventLoopGroup group = prts$epollGroup;
            if (group == null) {
                synchronized (PRTS_EVENT_GROUP_LOCK) {
                    group = prts$epollGroup;
                    if (group == null) {
                        group = new EpollEventLoopGroup(capped, new ThreadFactoryBuilder()
                            .setNameFormat("Netty Epoll Server IO #%d")
                            .setDaemon(true)
                            .setThreadFactory(r -> new Thread(serverGroup, r))
                            .build());
                        prts$epollGroup = group;
                    }
                }
            }
            return group;
        }
        if (supplier == SERVER_EVENT_GROUP) {
            NioEventLoopGroup group = prts$nioGroup;
            if (group == null) {
                synchronized (PRTS_EVENT_GROUP_LOCK) {
                    group = prts$nioGroup;
                    if (group == null) {
                        group = new NioEventLoopGroup(capped, new ThreadFactoryBuilder()
                            .setNameFormat("Netty Server IO #%d")
                            .setDaemon(true)
                            .setThreadFactory(r -> new Thread(serverGroup, r))
                            .build());
                        prts$nioGroup = group;
                    }
                }
            }
            return group;
        }
        return original.call(supplier);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true)
    private void prts$parallelConnectionTicks(CallbackInfo ci) {
        PlayerRegionParallelRuntime.flushAllMoves();
        if (!KernelSettings.entityParallel()) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        List<Connection> snapshot;
        synchronized (this.connections) {
            if (this.connections.size() < 2) {
                for (int i = 0, n = this.connections.size(); i < n; i++) {
                    Connection c = this.connections.get(i);
                    if ((Object) c instanceof PlayerRegionParallelRuntime.CoalescedFlushBridge fb
                        && fb.prts$consumeFlushDirty()) {
                        c.flushChannel();
                    }
                }
                return;
            }
            snapshot = new ArrayList<>(this.connections);
        }

        PlayerRegionParallelRuntime.runParallelConnectionTicks(snapshot, this::prts$tickOneSerial);

        boolean anyDisconnected = false;
        for (int i = 0, n = snapshot.size(); i < n; i++) {
            Connection conn = snapshot.get(i);
            if (!conn.isConnecting() && !conn.isConnected()) {
                anyDisconnected = true;
            } else if ((Object) conn instanceof PlayerRegionParallelRuntime.CoalescedFlushBridge fb
                && fb.prts$consumeFlushDirty()) {
                conn.flushChannel();
            }
        }
        if (anyDisconnected) {
            synchronized (this.connections) {
                Iterator<Connection> iterator = this.connections.iterator();
                while (iterator.hasNext()) {
                    Connection conn = iterator.next();
                    if (!conn.isConnecting() && !conn.isConnected()) {
                        iterator.remove();
                        conn.handleDisconnection();
                    }
                }
            }
        }
        ci.cancel();
    }

    @Unique
    private void prts$tickOneSerial(Connection connection) {
        if (connection.isConnecting() || !connection.isConnected()) {
            return;
        }
        try {
            connection.tick();
        } catch (Exception exception) {
            if (connection.isMemoryConnection()) {
                throw new ReportedException(
                    CrashReport.forThrowable(exception, "Ticking memory connection"));
            }
            LOGGER.warn("Failed to handle packet for {}",
                connection.getLoggableAddress(this.server.logIPs()), exception);
            Component msg = Component.literal("Internal server error");
            connection.send(new ClientboundDisconnectPacket(msg),
                PacketSendListener.thenRun(() -> connection.disconnect(msg)));
            connection.setReadOnly();
        }
    }
}
