/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Routes entity-initiated explosions and block events synchronously to the parked server thread
 * so creeper, ghast, fireball, and TNT detonations preserve exact world/event semantics without
 * concurrent chunk or block-entity mutations. */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelWorldGateMixin {

    @Inject(method = "explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/Explosion;",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerExplode(Entity source, DamageSource damageSource,
                                        ExplosionDamageCalculator calculator,
                                        double x, double y, double z, float radius, boolean fire,
                                        Level.ExplosionInteraction interaction,
                                        ParticleOptions smallExplosionParticles,
                                        ParticleOptions largeExplosionParticles,
                                        Holder<SoundEvent> explosionSound,
                                        CallbackInfoReturnable<Explosion> cir) {
        if (!OwnerWorkerSideEffects.active() || !OwnerHostEventDispatch.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        Explosion explosion = OwnerWorkerSideEffects.runOnHost(() -> self.explode(source,
            damageSource, calculator, x, y, z, radius, fire, interaction,
            smallExplosionParticles, largeExplosionParticles, explosionSound));
        cir.setReturnValue(explosion);
    }

    @Inject(method = "blockEvent(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;II)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerBlockEvent(BlockPos pos, Block block, int param1, int param2,
                                           CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active() || !OwnerHostEventDispatch.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        BlockPos immutable = pos.immutable();
        OwnerWorkerSideEffects.runOnHost(() -> {
            self.blockEvent(immutable, block, param1, param2);
            return null;
        });
        ci.cancel();
    }

    @Inject(method = "tickPassenger(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$skipDeferredVehiclePassenger(Entity vehicle, Entity passenger,
                                                   CallbackInfo ci) {
        if (ServerThreadOwnerPhase.isDeferred(vehicle)) {
            ci.cancel();
        }
    }
}
