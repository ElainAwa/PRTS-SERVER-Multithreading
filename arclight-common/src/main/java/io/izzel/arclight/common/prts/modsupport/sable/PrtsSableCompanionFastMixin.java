/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import io.izzel.arclight.common.prts.support.PrtsSableSpatialGrid;
import net.minecraft.core.Position;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces O(N) SubLevel broad-phase scans with the published 64x64 coarse spatial grid and adds
 * a zero-allocation primitive fast path to all five ActiveSableCompanion.distanceSquaredWithSubLevels
 * overloads when both endpoints lie in the main world.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.ActiveSableCompanion", remap = false)
public abstract class PrtsSableCompanionFastMixin {

    @Unique
    private static boolean prts$bothOutsideSubLevels(Level level, double ax, double az, double bx, double bz) {
        return PrtsSableBridge.bothOutsideSubLevelBounds(
            level, Mth.floor(ax) >> 4, Mth.floor(az) >> 4, Mth.floor(bx) >> 4, Mth.floor(bz) >> 4);
    }

    @Inject(method = "getAllIntersecting", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastSpatialBroadPhase(Level level, @Coerce Object boundingBox,
                                            CallbackInfoReturnable<Iterable<?>> cir) {
        if (level == null || level.isClientSide) {
            return;
        }
        Iterable<?> hits = PrtsSableSpatialGrid.queryIntersecting(level, boundingBox);
        if (hits != null) {
            cir.setReturnValue(hits);
        }
    }

    @Inject(
        method = "distanceSquaredWithSubLevels(Lnet/minecraft/world/level/Level;Lorg/joml/Vector3dc;Lorg/joml/Vector3dc;)D",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastDistVecVec(Level level, Vector3dc a, Vector3dc b, CallbackInfoReturnable<Double> cir) {
        double ax = a.x();
        double az = a.z();
        double bx = b.x();
        double bz = b.z();
        if (prts$bothOutsideSubLevels(level, ax, az, bx, bz)) {
            double dx = ax - bx;
            double dy = a.y() - b.y();
            double dz = az - bz;
            cir.setReturnValue(dx * dx + dy * dy + dz * dz);
        }
    }

    @Inject(
        method = "distanceSquaredWithSubLevels(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/Position;Lnet/minecraft/core/Position;)D",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastDistPosPos(Level level, Position a, Position b, CallbackInfoReturnable<Double> cir) {
        double ax = a.x();
        double az = a.z();
        double bx = b.x();
        double bz = b.z();
        if (prts$bothOutsideSubLevels(level, ax, az, bx, bz)) {
            double dx = ax - bx;
            double dy = a.y() - b.y();
            double dz = az - bz;
            cir.setReturnValue(dx * dx + dy * dy + dz * dz);
        }
    }

    @Inject(
        method = "distanceSquaredWithSubLevels(Lnet/minecraft/world/level/Level;Lorg/joml/Vector3dc;DDD)D",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastDistVecCoords(Level level, Vector3dc a, double bx, double by, double bz,
                                        CallbackInfoReturnable<Double> cir) {
        double ax = a.x();
        double az = a.z();
        if (prts$bothOutsideSubLevels(level, ax, az, bx, bz)) {
            double dx = ax - bx;
            double dy = a.y() - by;
            double dz = az - bz;
            cir.setReturnValue(dx * dx + dy * dy + dz * dz);
        }
    }

    @Inject(
        method = "distanceSquaredWithSubLevels(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/Position;DDD)D",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastDistPosCoords(Level level, Position a, double bx, double by, double bz,
                                        CallbackInfoReturnable<Double> cir) {
        double ax = a.x();
        double az = a.z();
        if (prts$bothOutsideSubLevels(level, ax, az, bx, bz)) {
            double dx = ax - bx;
            double dy = a.y() - by;
            double dz = az - bz;
            cir.setReturnValue(dx * dx + dy * dy + dz * dz);
        }
    }

    @Inject(
        method = "distanceSquaredWithSubLevels(Lnet/minecraft/world/level/Level;DDDDDD)D",
        at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastDistCoordsCoords(Level level, double ax, double ay, double az,
                                           double bx, double by, double bz, CallbackInfoReturnable<Double> cir) {
        if (prts$bothOutsideSubLevels(level, ax, az, bx, bz)) {
            double dx = ax - bx;
            double dy = ay - by;
            double dz = az - bz;
            cir.setReturnValue(dx * dx + dy * dy + dz * dz);
        }
    }
}
