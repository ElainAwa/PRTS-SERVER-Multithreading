/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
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

/** Binds ServerLevel scheduled-tick queues to TickParallelRuntime and isolates non-chunk-local
 * side effects (navigation recomputation, POI changes, sounds/particles, block events, spawns)
 * raised inside parallel tick islands so disjoint islands never race on level-global collections. */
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
    private PathTypeCache pathTypesByPosCache;

    @Shadow
    @Final
    Set<Mob> navigatingMobs;

    @Shadow
    volatile boolean isUpdatingNavigations;

    @Shadow
    public abstract ServerChunkCache getChunkSource();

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

    @Inject(method = "sendBlockUpdated(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$isolateWorkerSendBlockUpdated(BlockPos pos, BlockState oldState,
                                                    BlockState newState, int flags, CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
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
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.sendBlockUpdated(immutable, oldState, newState, flags));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.sendBlockUpdated(immutable, oldState, newState, flags));
            ci.cancel();
            return;
        }
        if (OwnerBodyMarker.active()) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            if (OwnerReadDemand.deferChunkLifecycleIfInWave(
                () -> self.sendBlockUpdated(immutable, oldState, newState, flags))) {
                ci.cancel();
            }
            return;
        }
        if (OwnerReadDemand.isWaveDeferralActive()) {
            ServerLevel self = (ServerLevel) (Object) this;
            this.getChunkSource().blockChanged(pos);
            this.pathTypesByPosCache.invalidate(pos);
            VoxelShape oldShape = oldState.getCollisionShape(self, pos);
            VoxelShape newShape = newState.getCollisionShape(self, pos);
            if (Shapes.joinIsNotEmpty(oldShape, newShape, BooleanOp.NOT_SAME)) {
                BlockPos immutable = pos.immutable();
                if (!OwnerReadDemand.deferChunkLifecycleIfInWave(() -> this.prts$recomputeNavigations(immutable))) {
                    this.prts$recomputeNavigations(immutable);
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "onBlockStateChange(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerPoiChange(BlockPos pos, BlockState oldState, BlockState newState,
                                           CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            scope.deferPostAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.onBlockStateChange(immutable, oldState, newState));
            ci.cancel();
        }
    }

    @Inject(method = "blockEvent(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;II)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerBlockEvent(BlockPos pos, Block block, int p1, int p2, CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            scope.deferPostAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            beScope.deferPostAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos.immutable();
            modScope.deferWorldSyncAction(() -> self.blockEvent(immutable, block, p1, p2));
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferTickSoundPos(Player except, double x, double y, double z,
                                        Holder<SoundEvent> sound, SoundSource source,
                                        float volume, float pitch, long seed, CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            scope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            beScope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            modScope.deferPostAction(() -> self.playSeededSound(except, x, y, z, sound, source, volume, pitch, seed));
            ci.cancel();
        }
    }

    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferTickSoundEntity(Player except, Entity entity, Holder<SoundEvent> sound,
                                           SoundSource source, float volume, float pitch,
                                           long seed, CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            scope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            beScope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            modScope.deferPostAction(() -> self.playSeededSound(except, entity, sound, source, volume, pitch, seed));
            ci.cancel();
        }
    }

    @Inject(method = "levelEvent(Lnet/minecraft/world/entity/player/Player;ILnet/minecraft/core/BlockPos;I)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferTickLevelEvent(Player except, int type, BlockPos pos, int data,
                                          CallbackInfo ci) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos == null ? null : pos.immutable();
            scope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos == null ? null : pos.immutable();
            beScope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            BlockPos immutable = pos == null ? null : pos.immutable();
            modScope.deferPostAction(() -> self.levelEvent(except, type, immutable, data));
            ci.cancel();
        }
    }

    @Inject(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I",
        at = @At("HEAD"), cancellable = true)
    private <T extends ParticleOptions> void prts$deferTickParticles(
            T type, double x, double y, double z, int count,
            double xDist, double yDist, double zDist, double speed,
            CallbackInfoReturnable<Integer> cir) {
        TickParallelRuntime.Scope scope = TickParallelRuntime.current();
        if (scope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            scope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
            return;
        }
        BlockEntityParallelRuntime.Scope beScope = BlockEntityParallelRuntime.current();
        if (beScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            beScope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
            return;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null) {
            ServerLevel self = (ServerLevel) (Object) this;
            modScope.deferPostAction(() -> self.sendParticles(type, x, y, z, count, xDist, yDist, zDist, speed));
            cir.setReturnValue(0);
        }
    }

    // Defer worker gameEvent dispatches to deterministic post-wave flush so LevelChunk's
    // non-concurrent gameEventListenerRegistrySections map is never mutated off the server thread.
    @Inject(method = "gameEvent(Lnet/minecraft/core/Holder;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerGameEvent(Holder<GameEvent> holder, Vec3 pos,
                                           GameEvent.Context context, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityOrChunkParallelFast()
            && holder != null
            && io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack.canSkipFullGameEvent(
                self, pos, holder.value().notificationRadius())) {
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
            boolean canDefer = isDropOrProjectile
                || org.bukkit.event.entity.CreatureSpawnEvent.getHandlerList().getRegisteredListeners().length == 0;
            if (canDefer) {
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
        if ((!TickParallelRuntime.active() && !BlockEntityParallelRuntime.active() && !ModWaveScope.active())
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
