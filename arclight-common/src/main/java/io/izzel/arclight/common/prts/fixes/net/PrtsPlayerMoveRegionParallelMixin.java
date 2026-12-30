/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.Util;
import net.minecraft.core.SectionPos;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Batches eligible intra-chunk ServerboundMovePlayerPackets on ServerGamePacketListenerImpl for
 * spatially disjoint parallel execution, flushes pending moves on teleport/disconnect/serial-tick,
 * and defers worker-side anti-cheat rubberband teleports back to post-wave server-thread flush. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class PrtsPlayerMoveRegionParallelMixin
        implements PlayerRegionParallelRuntime.MovePacketBridge {

    @Shadow
    public ServerPlayer player;

    @Shadow
    private int tickCount;

    @Shadow
    private Vec3 awaitingPositionFromClient;

    @Shadow
    private boolean clientIsFloating;

    @Shadow
    private int aboveGroundTickCount;

    @Shadow
    public abstract void teleport(double x, double y, double z, float yaw, float pitch,
                                  Set<RelativeMovement> relative);

    @Unique
    private List<ServerboundMovePlayerPacket> prts$queuedMoves;

    @Unique
    private List<Runnable> prts$postMoveActions;

    @Unique
    private InteractionHand prts$queuedSwingHand;

    @Override
    public InteractionHand prts$drainQueuedSwing() {
        InteractionHand hand = this.prts$queuedSwingHand;
        this.prts$queuedSwingHand = null;
        return hand;
    }

    @Override
    public boolean prts$isMoveBatchEligible(ServerboundMovePlayerPacket packet) {
        if (packet == null || this.player == null || this.tickCount <= 0
            || this.awaitingPositionFromClient != null || this.prts$hasPostMoveActions()) {
            return false;
        }
        if (this.player.getClass() != ServerPlayer.class
            || !this.player.isAlive() || this.player.isRemoved() || this.player.wonGame
            || ((ServerPlayerBridge) this.player).bridge$isMovementBlocked()
            || this.player.fallDistance > 2.5F
            || this.player.isPassenger() || this.player.isVehicle()
            || this.player.isSleeping() || this.player.isChangingDimension()
            || this.player.isFallFlying() || this.player.isAutoSpinAttack()
            || this.player.portalProcess != null) {
            return false;
        }
        ServerLevel level = this.player.serverLevel();
        if (!MultiWorldTickRuntime.isParallelEligible(level)) {
            return false;
        }
        double rx = packet.getX(this.player.getX());
        double ry = packet.getY(this.player.getY());
        double rz = packet.getZ(this.player.getZ());
        float ryaw = packet.getYRot(this.player.getYRot());
        float rpitch = packet.getXRot(this.player.getXRot());
        if (!Double.isFinite(rx) || !Double.isFinite(ry) || !Double.isFinite(rz)
            || !Float.isFinite(ryaw) || !Float.isFinite(rpitch)
            || Math.abs(rx) > 3.0E7D || Math.abs(ry) > 2.0E7D || Math.abs(rz) > 3.0E7D) {
            return false;
        }
        double dx = rx - this.player.getX();
        double dy = ry - this.player.getY();
        double dz = rz - this.player.getZ();
        if (dx * dx + dy * dy + dz * dz > 16.0D) {
            return false;
        }
        int toCx = Mth.floor(rx) >> 4;
        int toCz = Mth.floor(rz) >> 4;
        if (io.izzel.arclight.common.prts.support.PrtsSableBridge.isTrackingSubLevel(this.player)
            || io.izzel.arclight.common.prts.support.PrtsSableBridge.isInSubLevelBounds(level, toCx, toCz)) {
            return false;
        }
        var holder = ((io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor) level.getChunkSource().chunkMap)
            .prts$visibleChunk(net.minecraft.world.level.ChunkPos.asLong(toCx, toCz));
        return holder != null
            && (holder.getTickingChunk() != null
                || holder.getChunkIfPresentUnchecked(net.minecraft.world.level.chunk.status.ChunkStatus.FULL) != null);
    }

    @Override
    public boolean prts$isTickParallelEligible(boolean foodListeners) {
        ServerPlayer sp = this.player;
        if (sp == null || sp.getClass() != ServerPlayer.class
            || !sp.isAlive() || sp.isRemoved() || sp.wonGame
            || sp.isPassenger() || sp.isVehicle()
            || sp.isSleeping() || sp.isChangingDimension()
            || sp.portalProcess != null
            || sp.containerMenu != sp.inventoryMenu
            || (sp.gameMode instanceof PlayerRegionParallelRuntime.GameModeBridge gm
                && gm.prts$isDestroyingOrDelayed())
            || sp.getY() < sp.serverLevel().getMinBuildHeight() - 32) {
            return false;
        }
        if (!sp.getAbilities().mayfly && this.clientIsFloating && this.aboveGroundTickCount >= 70) {
            return false;
        }
        if (!sp.getAbilities().invulnerable) {
            if (sp.hurtTime > 0 || sp.isOnFire() || sp.isInLava()
                || sp.getAirSupply() < sp.getMaxAirSupply()) {
                return false;
            }
            FoodData food = sp.getFoodData();
            if (sp.getHealth() <= 0.0F || food.getFoodLevel() <= 0) {
                return false;
            }
            if (foodListeners
                && ((sp.getHealth() < sp.getMaxHealth() && food.getFoodLevel() >= 18)
                    || food.getExhaustionLevel() >= 3.5F)) {
                return false;
            }
        }
        ServerLevel level = sp.serverLevel();
        if (!MultiWorldTickRuntime.isParallelEligible(level)) {
            return false;
        }
        int idleMins = level.getServer().getPlayerIdleTimeout();
        if (idleMins > 0 && sp.getLastActionTime() > 0L
            && Util.getMillis() - sp.getLastActionTime() > (long) idleMins * 60_000L - 1_000L) {
            return false;
        }
        var holder = ((io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor) level.getChunkSource().chunkMap)
            .prts$visibleChunk(net.minecraft.world.level.ChunkPos.asLong(sp.getBlockX() >> 4, sp.getBlockZ() >> 4));
        return holder != null
            && (holder.getTickingChunk() != null
                || holder.getChunkIfPresentUnchecked(net.minecraft.world.level.chunk.status.ChunkStatus.FULL) != null);
    }

    @Override
    public void prts$queueMovePacket(ServerboundMovePlayerPacket packet) {
        if (this.prts$queuedMoves == null) {
            this.prts$queuedMoves = new ArrayList<>(2);
        }
        this.prts$queuedMoves.add(packet);
    }

    @Override
    public boolean prts$hasQueuedMoves() {
        return this.prts$queuedMoves != null && !this.prts$queuedMoves.isEmpty();
    }

    @Override
    public List<ServerboundMovePlayerPacket> prts$drainQueuedMoves() {
        List<ServerboundMovePlayerPacket> list = this.prts$queuedMoves;
        if (list == null || list.isEmpty()) {
            return null;
        }
        List<ServerboundMovePlayerPacket> drained = new ArrayList<>(list);
        list.clear();
        return drained;
    }

    @Override
    public void prts$queuePostMoveAction(Runnable action) {
        if (this.prts$postMoveActions == null) {
            this.prts$postMoveActions = new ArrayList<>(2);
        }
        this.prts$postMoveActions.add(action);
    }

    @Override
    public boolean prts$hasPostMoveActions() {
        return this.prts$postMoveActions != null && !this.prts$postMoveActions.isEmpty();
    }

    @Override
    public List<Runnable> prts$drainPostMoveActions() {
        List<Runnable> list = this.prts$postMoveActions;
        if (list == null || list.isEmpty()) {
            return null;
        }
        List<Runnable> drained = new ArrayList<>(list);
        list.clear();
        return drained;
    }

    @Inject(method = "handleMovePlayer", cancellable = true, at = @At(value = "INVOKE",
        shift = At.Shift.AFTER,
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void prts$enqueueIntraChunkMove(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isFlushingMoves()
            && !PlayerRegionParallelRuntime.isWorkerActive()
            && this.prts$hasPostMoveActions()) {
            ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
            this.prts$queuePostMoveAction(() -> self.handleMovePlayer(packet));
            ci.cancel();
            return;
        }
        if (PlayerRegionParallelRuntime.tryEnqueueMove(
            (ServerGamePacketListenerImpl) (Object) this, packet)) {
            ci.cancel();
        }
    }

    @Inject(method = "handleAnimate", cancellable = true, at = @At(value = "INVOKE",
        shift = At.Shift.AFTER,
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void prts$batchArmSwingWithMoves(ServerboundSwingPacket packet, CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isFlushingMoves()
            && !PlayerRegionParallelRuntime.isWorkerActive()
            && io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityParallel()
            && this.prts$hasQueuedMoves()
            && !this.prts$hasPostMoveActions()
            && org.bukkit.event.player.PlayerAnimationEvent.getHandlerList().getRegisteredListeners().length == 0) {
            this.prts$queuedSwingHand = packet.getHand();
            ci.cancel();
        }
    }

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE",
        shift = At.Shift.AFTER,
        target = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/server/level/ServerLevel;)V"))
    private void prts$flushMovesBeforeAction(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isFlushingMoves()
            && !PlayerRegionParallelRuntime.isWorkerActive()
            && (this.prts$hasQueuedMoves() || this.prts$hasPostMoveActions())) {
            PlayerRegionParallelRuntime.flushConnection((ServerGamePacketListenerImpl) (Object) this);
        }
    }

    @Inject(method = "teleport(DDDFFLjava/util/Set;)V", at = @At("HEAD"), cancellable = true)
    private void prts$flushOrDeferTeleport(double x, double y, double z, float yaw, float pitch,
                                           Set<RelativeMovement> relative, CallbackInfo ci) {
        if (PlayerRegionParallelRuntime.isWorkerActive()) {
            if (OwnerWorkerSideEffects.deferBroadcast(
                () -> this.teleport(x, y, z, yaw, pitch, relative))) {
                ci.cancel();
            }
            return;
        }
        PlayerRegionParallelRuntime.flushConnection((ServerGamePacketListenerImpl) (Object) this);
    }

    @Inject(method = "onDisconnect(Lnet/minecraft/network/DisconnectionDetails;)V", at = @At("HEAD"))
    private void prts$flushMovesOnDisconnect(DisconnectionDetails details, CallbackInfo ci) {
        PlayerRegionParallelRuntime.flushConnection((ServerGamePacketListenerImpl) (Object) this);
    }

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void prts$flushMovesOnSerialTick(CallbackInfo ci) {
        if (!PlayerRegionParallelRuntime.isWorkerActive()) {
            PlayerRegionParallelRuntime.flushConnection((ServerGamePacketListenerImpl) (Object) this);
        }
    }
}
