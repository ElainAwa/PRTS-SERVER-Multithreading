/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Defers ServerLevel entity broadcasts, sounds, level events, and particle dispatches initiated
 * inside owner worker bodies so workers never iterate the non-concurrent players list or emit
 * packets out of frozen seat order. */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelBroadcastMixin {

    @Inject(method = "broadcastEntityEvent(Lnet/minecraft/world/entity/Entity;B)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferBroadcastEntityEvent(Entity entity, byte state, CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(() -> self.broadcastEntityEvent(entity, state))) {
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferPlaySeededSoundPos(Player except, double x, double y, double z,
                                              Holder<SoundEvent> sound, SoundSource source,
                                              float volume, float pitch, long seed,
                                              CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(
            () -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed))) {
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferPlaySeededSoundEntity(Player except, Entity entity,
                                                 Holder<SoundEvent> sound, SoundSource source,
                                                 float volume, float pitch, long seed,
                                                 CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(
            () -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed))) {
            ci.cancel();
        }
    }

    @Inject(method = "levelEvent(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferLevelEvent(Player except, int type, BlockPos pos, int data,
                                      CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        BlockPos immutablePos = pos == null ? null : pos.immutable();
        if (OwnerWorkerSideEffects.deferBroadcast(
            () -> self.levelEvent(except, type, immutablePos, data))) {
            ci.cancel();
        }
    }

    @Inject(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I",
        at = @At("HEAD"), cancellable = true)
    private <T extends ParticleOptions> void prts$deferSendParticles(
            T type, double x, double y, double z, int count,
            double xDist, double yDist, double zDist, double speed,
            CallbackInfoReturnable<Integer> cir) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (OwnerWorkerSideEffects.deferBroadcast(
            () -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed))) {
            cir.setReturnValue(0);
        }
    }
}
