/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ScalarBlockCollisionEngine;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Routes {@link Entity#collideBoundingBox} through the zero-allocation 2-bit scalar AABB fast
 * path and eliminates the per-tick {@code Stream.noneMatch} allocation in {@link Entity#move}. */
@Mixin(Entity.class)
public abstract class PrtsEntityCollisionFastMixin {

    @Inject(
        method = "collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;",
        at = @At("HEAD"),
        cancellable = true)
    private static void prts$scalarCollideBoundingBox(Entity entity, Vec3 vec, AABB collisionBox,
                                                      Level level, List<VoxelShape> potentialHits,
                                                      CallbackInfoReturnable<Vec3> cir) {
        if (!KernelSettings.entityParallelFast()) {
            return;
        }
        Vec3 fast = ScalarBlockCollisionEngine.tryCollideBoundingBox(
            entity, vec, collisionBox, level, potentialHits);
        if (fast != null) {
            cir.setReturnValue(fast);
        }
    }

    @WrapOperation(
        method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockStatesIfLoaded(Lnet/minecraft/world/phys/AABB;)Ljava/util/stream/Stream;",
            ordinal = 0))
    private Stream<BlockState> prts$zeroAllocMoveFireCheck(Level level, AABB box,
                                                           Operation<Stream<BlockState>> original,
                                                           @Share("prts$moveFireHandled") LocalBooleanRef handled,
                                                           @Share("prts$moveFireNoneMatch") LocalBooleanRef noneMatch) {
        if (KernelSettings.entityParallelFast()) {
            int fast = ScalarBlockCollisionEngine.tryNoneMatchFireOrLava(level, box);
            if (fast >= 0) {
                handled.set(true);
                noneMatch.set(fast == 1);
                return null;
            }
        }
        handled.set(false);
        return original.call(level, box);
    }

    @WrapOperation(
        method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/stream/Stream;noneMatch(Ljava/util/function/Predicate;)Z",
            ordinal = 0))
    private boolean prts$consumeZeroAllocMoveFireCheck(Stream<?> stream, Predicate<?> predicate,
                                                       Operation<Boolean> original,
                                                       @Share("prts$moveFireHandled") LocalBooleanRef handled,
                                                       @Share("prts$moveFireNoneMatch") LocalBooleanRef noneMatch) {
        if (stream == null && handled.get()) {
            handled.set(false);
            return noneMatch.get();
        }
        handled.set(false);
        return original.call(stream, predicate);
    }
}
