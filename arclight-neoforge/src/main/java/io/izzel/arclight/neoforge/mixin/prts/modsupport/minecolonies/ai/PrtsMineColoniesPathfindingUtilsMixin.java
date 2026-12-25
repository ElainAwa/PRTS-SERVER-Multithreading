/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces PathfindingUtils.trackingMap with an O(1) empty-fast-path ConcurrentHashMap and makes
 * trackByType concurrent so per-tick path tracking checks stay lock-free and zero-scan when unused. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.pathfinding.PathfindingUtils", remap = false)
public abstract class PrtsMineColoniesPathfindingUtilsMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    public static Map<UUID, UUID> trackingMap;

    @Mutable
    @Final
    @Shadow(remap = false)
    public static Map<String, UUID> trackByType;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useFastConcurrentTrackingMaps(CallbackInfo ci) {
        trackingMap = PrtsModConcurrency.newFastEmptyConcurrentMap(trackingMap);
        trackByType = trackByType == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(trackByType);
    }
}
