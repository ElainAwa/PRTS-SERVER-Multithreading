/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.horse.SkeletonHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.level.material.Fluid;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

/** Binds ServerLevel scheduled-tick queues to TickParallelRuntime and gates worker entity spawns
 * and explosions while exposing navigation recomputation and thunder helpers on TickLevelBridge. */
@Mixin(ServerLevel.class)
public abstract class PrtsServerLevelTickParallelMixin implements TickParallelRuntime.TickLevelBridge {

    @Shadow
    @Final
    private LevelTicks<Block> blockTicks;

    @Shadow
    @Final
    private LevelTicks<Fluid> fluidTicks;

    @Shadow
    @Final
    Set<Mob> navigatingMobs;

    @Shadow
    volatile boolean isUpdatingNavigations;

    @Shadow
    protected abstract BlockPos findLightningTargetAround(BlockPos pos);

    @Unique
    private boolean prts$ticksBound;

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void prts$bindLevelTicks(CallbackInfo ci) {
        if (!this.prts$ticksBound) {
            ServerLevel self = (ServerLevel) (Object) this;
            if ((Object) this.blockTicks instanceof TickParallelRuntime.LevelTicksOwnerBridge b) {
                b.prts$bindOwner(self, false);
            }
            if ((Object) this.fluidTicks instanceof TickParallelRuntime.LevelTicksOwnerBridge f) {
                f.prts$bindOwner(self, true);
            }
            this.prts$ticksBound = true;
        }
    }

    @Inject(method = "addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateTickAddFreshEntity(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (NaturalSpawnerParallelRuntime.tryDeferSpawn(entity)) {
            cir.setReturnValue(true);
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        boolean inTick = TickParallelRuntime.active();
        boolean inBe = BlockEntityParallelRuntime.active();
        boolean inMod = ModWaveScope.active();
        if ((!inTick && !inBe && !inMod) || !OwnerHostEventDispatch.active()) {
            return;
        }
        if (entity != null && !(entity instanceof Player) && !entity.isVehicle() && !entity.isPassenger()) {
            boolean isDropOrProjectile = entity instanceof net.minecraft.world.entity.item.ItemEntity
                || entity instanceof net.minecraft.world.entity.ExperienceOrb
                || entity instanceof net.minecraft.world.entity.projectile.Projectile;
            if (isDropOrProjectile) {
                CreatureSpawnEvent.SpawnReason reason = OwnerWorkerSideEffects.takeSpawnReason();
                boolean queued = ModWaveScope.deferOnActiveWorkerScope(() -> {
                    if (!entity.isRemoved() && self.getEntity(entity.getUUID()) == null) {
                        if (reason != null) {
                            ((WorldBridge) self).bridge$pushAddEntityReason(reason);
                        }
                        self.addFreshEntity(entity);
                    }
                });
                if (queued) {
                    cir.setReturnValue(true);
                    return;
                }
            }
        }
        if (inTick) {
            TickParallelRuntime.noteHostEscalation();
        }
        cir.setReturnValue(Boolean.TRUE.equals(
            OwnerHostEventDispatch.callOnHost(() -> self.addFreshEntity(entity))));
    }

    @Inject(method = "explode(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Level$ExplosionInteraction;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)Lnet/minecraft/world/level/Explosion;",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateTickExplode(Entity source, DamageSource damageSource,
                                      ExplosionDamageCalculator calculator,
                                      double x, double y, double z, float radius, boolean fire,
                                      Level.ExplosionInteraction interaction,
                                      ParticleOptions smallExplosionParticles,
                                      ParticleOptions largeExplosionParticles,
                                      Holder<SoundEvent> explosionSound,
                                      CallbackInfoReturnable<Explosion> cir) {
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null && modScope.isSectionScoped()) {
            throw modScope.failClosedSectionEscape(BlockPos.containing(x, y, z));
        }
        if ((!TickParallelRuntime.active() && !BlockEntityParallelRuntime.active() && modScope == null)
            || !OwnerHostEventDispatch.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        if (TickParallelRuntime.active()) {
            TickParallelRuntime.noteHostEscalation();
        }
        cir.setReturnValue(OwnerHostEventDispatch.callOnHost(() -> self.explode(source,
            damageSource, calculator, x, y, z, radius, fire, interaction,
            smallExplosionParticles, largeExplosionParticles, explosionSound)));
    }

    @Override
    public void prts$recomputeNavigations(BlockPos pos) {
        List<PathNavigation> toRecompute = new ObjectArrayList<>();
        Iterable<Mob> candidates = io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityOrChunkParallelFast()
            ? ((io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialNavigationIndex.Bridge) this)
                .prts$navigationIndex().candidatesFor(pos)
            : this.navigatingMobs;
        for (Mob mob : candidates) {
            PathNavigation nav = mob.getNavigation();
            if (nav.shouldRecomputePath(pos)) {
                toRecompute.add(nav);
            }
        }
        if (toRecompute.isEmpty()) {
            return;
        }
        this.isUpdatingNavigations = true;
        try {
            for (int i = 0, n = toRecompute.size(); i < n; i++) {
                toRecompute.get(i).recomputePath();
            }
        } finally {
            this.isUpdatingNavigations = false;
        }
    }

    @Override
    public void prts$tickThunder(LevelChunk chunk) {
        ServerLevel self = (ServerLevel) (Object) this;
        ChunkPos cp = chunk.getPos();
        BlockPos target = this.findLightningTargetAround(
            self.getBlockRandomPos(cp.getMinBlockX(), 0, cp.getMinBlockZ(), 15));
        if (!self.isRainingAt(target)) {
            return;
        }
        DifficultyInstance difficulty = self.getCurrentDifficultyAt(target);
        boolean spawnTrap = self.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
            && self.random.nextDouble() < (double) difficulty.getEffectiveDifficulty() * 0.01D
            && !self.getBlockState(target.below()).is(Blocks.LIGHTNING_ROD);
        if (spawnTrap) {
            SkeletonHorse horse = EntityType.SKELETON_HORSE.create(self);
            if (horse != null) {
                horse.setTrap(true);
                horse.setAge(0);
                horse.setPos(target.getX(), target.getY(), target.getZ());
                ((WorldBridge) self).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.LIGHTNING);
                self.addFreshEntity(horse);
            }
        }
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(self);
        if (bolt != null) {
            bolt.moveTo(Vec3.atBottomCenterOf(target));
            bolt.setVisualOnly(spawnTrap);
            self.addFreshEntity(bolt);
        }
    }
}
