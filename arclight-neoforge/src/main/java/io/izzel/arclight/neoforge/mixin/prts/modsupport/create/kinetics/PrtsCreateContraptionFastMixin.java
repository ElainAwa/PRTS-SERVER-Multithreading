/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.List;
import java.util.function.Predicate;

/** Accelerates server-side ContraptionCollider by short-circuiting zero-motion collide() calls and
 * single-pass filtering entities via swept contraption bounds and direct player anti-fly resets. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.ContraptionCollider", remap = false)
public abstract class PrtsCreateContraptionFastMixin {

    @Unique
    private static final ThreadLocal<Object[]> prts$activeContraption = PrtsModConcurrency.newThreadLocalSlot();

    @WrapMethod(
        method = "collide(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/Vec3;",
        remap = false)
    private static Vec3 prts$skipZeroMotionCollide(
        Vec3 motion, Entity entity, Operation<Vec3> original) {
        if (KernelSettings.modParallelFast()) {
            if (motion == null || motion.lengthSqr() == 0.0D) {
                return motion;
            }
            if (entity != null && entity.level() instanceof ServerLevel serverLevel
                    && PrtsModConcurrency.ContraptionSweptHelper.isUnobstructedOpenAirMove(serverLevel, entity, motion)) {
                return motion;
            }
        }
        return original.call(motion, entity);
    }

    @WrapMethod(
        method = "collideEntities(Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;)V",
        remap = false)
    private static void prts$trackActiveContraption(
        @Coerce Entity contraptionEntity, Operation<Void> original) {
        if (!KernelSettings.modParallelFast() || contraptionEntity == null) {
            original.call(contraptionEntity);
            return;
        }
        Object[] slot = prts$activeContraption.get();
        Object prev = slot[0];
        slot[0] = contraptionEntity;
        try {
            original.call(contraptionEntity);
        } finally {
            slot[0] = prev;
        }
    }

    @WrapOperation(
        method = "collideEntities(Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;"),
        remap = false)
    private static List<Entity> prts$filterServerContraptionCandidates(
        Level level,
        Class<Entity> entityClass,
        AABB envelope,
        Predicate<Entity> predicate,
        Operation<List<Entity>> original) {
        if (!KernelSettings.modParallelFast() || !(level instanceof ServerLevel serverLevel) || predicate == null) {
            return original.call(level, entityClass, envelope, predicate);
        }
        Object active = prts$activeContraption.get()[0];
        if (!(active instanceof Entity contraptionEntity)) {
            return original.call(level, entityClass, envelope, predicate);
        }
        List<Entity> precomputed =
            PrtsModConcurrency.ContraptionSweptHelper.consumeActiveCandidates(contraptionEntity);
        if (precomputed != null) {
            return precomputed;
        }
        AABB sweptBounds = PrtsModConcurrency.ContraptionSweptHelper.computeSweptWorldBounds(contraptionEntity);
        AABB queryBox = envelope;
        if (sweptBounds != null && envelope != null) {
            if (!envelope.intersects(sweptBounds)) {
                return List.of();
            }
            queryBox = envelope.intersect(sweptBounds);
        }
        Predicate<Entity> filtered = candidate ->
            candidate != null
                && !serverLevel.tickRateManager().isEntityFrozen(candidate)
                && PrtsModConcurrency.ContraptionSweptHelper.filterServerCandidate(candidate, sweptBounds, predicate);
        return original.call(level, entityClass, queryBox, filtered);
    }

    @WrapOperation(
        method = "collideEntities(Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;maxUpStep()F"),
        remap = false)
    private static float prts$captureEntityForObb(Entity entity, Operation<Float> original) {
        if (KernelSettings.modParallelFast()) {
            PrtsModConcurrency.ContraptionSweptHelper.setCurrentObbEntity(entity);
        }
        return original.call(entity);
    }

    @WrapOperation(
        method = "collideEntities(Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;setOnGround(Z)V"),
        remap = false)
    private static void prts$skipOpenAirSetOnGround(Entity entity, boolean onGround, Operation<Void> original) {
        if (KernelSettings.modParallelFast() && onGround
                && PrtsModConcurrency.ContraptionSweptHelper.canSkipRedundantSetOnGround(entity)) {
            return;
        }
        original.call(entity, onGround);
    }
}
