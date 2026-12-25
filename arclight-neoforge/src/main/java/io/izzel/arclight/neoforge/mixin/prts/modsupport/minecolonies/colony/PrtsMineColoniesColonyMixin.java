/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Replaces MineColonies Colony mutable waypoint/player collections with concurrent variants so
 * spatially sharded citizen ticks inside one colony never hit CME on shared colony maps. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.Colony", remap = false)
public abstract class PrtsMineColoniesColonyMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Object> wayPoints;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> visitingPlayers;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> attackingPlayers;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Long2ObjectMap<Object> claimData;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentColonyCollections(CallbackInfo ci) {
        this.wayPoints = this.wayPoints == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.wayPoints);
        this.visitingPlayers = this.visitingPlayers == null
            ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.visitingPlayers);
        this.attackingPlayers = this.attackingPlayers == null
            ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.attackingPlayers);
        this.claimData = PrtsModConcurrency.newCopyOnWriteLong2ObjectMap(this.claimData);
    }
}
