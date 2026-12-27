/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.bridge.core.world.level.LevelAccessorBridge;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.PrtsNotificationBusPolicy;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** High-priority unified off-thread deferral gate for ServerLevel notification buses.
 * Priority 1600 weaves at method HEAD ahead of default-priority mod injections so off-thread
 * worker notifications replay on the host thread before any third-party callback executes. */
@Mixin(value = ServerLevel.class, priority = 1600)
public abstract class PrtsServerLevelNotificationBusMixin {

    @Shadow
    @Final
    private PathTypeCache pathTypesByPosCache;

    @Shadow
    public abstract ServerChunkCache getChunkSource();

    @Unique
    private static boolean prts$tryWorkerHostFallback(ServerLevel self, Runnable replay) {
        MinecraftServer server = self.getServer();
        if (server == null) {
            return false;
        }
        if (PrtsNotificationBusPolicy.shouldFallbackWorkerToHost(
            KernelSettings.entityOrChunkParallelFast(),
            PrtsNotificationBusPolicy.isPrtsWorkerThread(),
            server.isSameThread())) {
            server.execute(replay);
            return true;
        }
        return false;
    }

    @Inject(method = "sendBlockUpdated(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busSendBlockUpdated(BlockPos pos, BlockState oldState, BlockState newState,
                                          int flags, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            this.getChunkSource().blockChanged(pos);
            this.pathTypesByPosCache.invalidate(pos);
            VoxelShape oldShape = oldState.getCollisionShape(self, pos);
            VoxelShape newShape = newState.getCollisionShape(self, pos);
            if (Shapes.joinIsNotEmpty(oldShape, newShape, BooleanOp.NOT_SAME)) {
                scope.deferNavInvalidation(pos);
            }
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.sendBlockUpdated(immutable, oldState, newState, flags));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.sendBlockUpdated(immutable, oldState, newState, flags));
            ci.cancel();
            return;
        }
        if (OwnerBodyMarker.active()) {
            BlockPos immutable = pos.immutable();
            if (OwnerReadDemand.deferChunkLifecycleIfInWave(
                () -> self.sendBlockUpdated(immutable, oldState, newState, flags))) {
                ci.cancel();
            }
            return;
        }
        if (OwnerReadDemand.isWaveDeferralActive()) {
            this.getChunkSource().blockChanged(pos);
            this.pathTypesByPosCache.invalidate(pos);
            VoxelShape oldShape = oldState.getCollisionShape(self, pos);
            VoxelShape newShape = newState.getCollisionShape(self, pos);
            if (Shapes.joinIsNotEmpty(oldShape, newShape, BooleanOp.NOT_SAME)) {
                BlockPos immutable = pos.immutable();
                TickParallelRuntime.TickLevelBridge bridge = (TickParallelRuntime.TickLevelBridge) this;
                if (!OwnerReadDemand.deferChunkLifecycleIfInWave(() -> bridge.prts$recomputeNavigations(immutable))) {
                    bridge.prts$recomputeNavigations(immutable);
                }
            }
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            BlockPos immutable = pos.immutable();
            if (OwnerWorkerSideEffects.deferBroadcast(
                () -> self.sendBlockUpdated(immutable, oldState, newState, flags))) {
                ci.cancel();
            }
            return;
        }
        if (prts$tryWorkerHostFallback(self, () -> self.sendBlockUpdated(pos.immutable(), oldState, newState, flags))) {
            ci.cancel();
        }
    }

    @Inject(method = "onBlockStateChange(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busOnBlockStateChange(BlockPos pos, BlockState oldState, BlockState newState,
                                            CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            BlockPos immutable = pos.immutable();
            scope.deferPostAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            BlockPos immutable = pos.immutable();
            if (OwnerWorkerSideEffects.deferBroadcast(() -> self.onBlockStateChange(immutable, oldState, newState))) {
                ci.cancel();
            }
            return;
        }
        if (prts$tryWorkerHostFallback(self, () -> self.onBlockStateChange(pos.immutable(), oldState, newState))) {
            ci.cancel();
        }
    }

    @Inject(method = "blockEvent(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;II)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busBlockEvent(BlockPos pos, Block block, int p1, int p2, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            BlockPos immutable = pos.immutable();
            scope.deferPostAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active() && OwnerHostEventDispatch.active()) {
            BlockPos immutable = pos.immutable();
            OwnerWorkerSideEffects.runOnHost(() -> {
                self.blockEvent(immutable, block, p1, p2);
                return null;
            });
            ci.cancel();
            return;
        }
        if (prts$tryWorkerHostFallback(self, () -> self.blockEvent(pos.immutable(), block, p1, p2))) {
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busPlaySeededSoundPos(Player except, double x, double y, double z,
                                            Holder<SoundEvent> sound, SoundSource source,
                                            float volume, float pitch, long seed, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            scope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            modScope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            if (OwnerWorkerSideEffects.deferBroadcast(
                () -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed))) {
                ci.cancel();
            }
            return;
        }
        if (prts$tryWorkerHostFallback(self,
            () -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed))) {
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busPlaySeededSoundEntity(Player except, Entity entity, Holder<SoundEvent> sound,
                                               SoundSource source, float volume, float pitch,
                                               long seed, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            scope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            modScope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            if (OwnerWorkerSideEffects.deferBroadcast(
                () -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed))) {
                ci.cancel();
            }
            return;
        }
        if (prts$tryWorkerHostFallback(self,
            () -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed))) {
            ci.cancel();
        }
    }

    @Inject(method = "levelEvent(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busLevelEvent(Player except, int type, BlockPos pos, int data, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            BlockPos immutable = pos == null ? null : pos.immutable();
            scope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            BlockPos immutable = pos == null ? null : pos.immutable();
            beScope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            BlockPos immutable = pos == null ? null : pos.immutable();
            modScope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            BlockPos immutable = pos == null ? null : pos.immutable();
            if (OwnerWorkerSideEffects.deferBroadcast(() -> self.levelEvent(except, type, immutable, data))) {
                ci.cancel();
            }
            return;
        }
        BlockPos immutable = pos == null ? null : pos.immutable();
        if (prts$tryWorkerHostFallback(self, () -> self.levelEvent(except, type, immutable, data))) {
            ci.cancel();
        }
    }

    @Inject(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I",
        at = @At("HEAD"), cancellable = true)
    private <T extends ParticleOptions> void prts$busSendParticles(
            T type, double x, double y, double z, int count,
            double xDist, double yDist, double zDist, double speed,
            CallbackInfoReturnable<Integer> cir) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            scope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            modScope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            if (OwnerWorkerSideEffects.deferBroadcast(
                () -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed))) {
                cir.setReturnValue(0);
            }
            return;
        }
        if (prts$tryWorkerHostFallback(self,
            () -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed))) {
            cir.setReturnValue(0);
        }
    }

    @Inject(method = "gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$busGameEvent(Holder<GameEvent> holder, Vec3 pos, GameEvent.Context context, CallbackInfo ci) {
        if (!((LevelAccessorBridge) this).arclight$isActual()) {
            ci.cancel();
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (KernelSettings.entityOrChunkParallelFast()
            && holder != null
            && GameEventFastTrack.canSkipFullGameEvent(self, pos, holder.value().notificationRadius())) {
            ci.cancel();
            return;
        }
        if (OwnerWorkerSideEffects.active()) {
            if (OwnerWorkerSideEffects.deferBroadcast(() -> self.gameEvent(holder, pos, context))) {
                ci.cancel();
            }
            return;
        }
        TickParallelRuntime.Scope tickScope = TickParallelRuntime.current();
        if (tickScope != null) {
            tickScope.deferPostAction(() -> self.gameEvent(holder, pos, context));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(() -> self.gameEvent(holder, pos, context));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            modScope.deferPostAction(() -> self.gameEvent(holder, pos, context));
            ci.cancel();
            return;
        }
        if (prts$tryWorkerHostFallback(self, () -> self.gameEvent(holder, pos, context))) {
            ci.cancel();
        }
    }
}
