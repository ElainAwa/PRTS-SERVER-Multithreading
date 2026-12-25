/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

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

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Replaces ColonyConnectionManager mutable maps, TreeMaps, and gatehouse list with concurrent structures. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.managers.ColonyConnectionManager", remap = false)
public abstract class PrtsMineColoniesColonyConnectionManagerMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Object> colonyConnections;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> gateHouses;

    @Mutable
    @Final
    @Shadow(remap = false)
    private TreeMap<Integer, Object> directlyConnectedColonies;

    @Mutable
    @Final
    @Shadow(remap = false)
    private TreeMap<Integer, Object> indirectlyConnectedColoniesCache;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Integer, Object> connectionEvents;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Object> pendingColonyConnections;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentConnectionCollections(CallbackInfo ci) {
        if (!(this.colonyConnections instanceof ConcurrentHashMap)) {
            this.colonyConnections = this.colonyConnections == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.colonyConnections);
        }
        if (!(this.gateHouses instanceof CopyOnWriteArrayList)) {
            this.gateHouses = this.gateHouses == null
                ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.gateHouses);
        }
        this.directlyConnectedColonies =
            PrtsModConcurrency.newSynchronizedSnapshotTreeMap(this.directlyConnectedColonies);
        this.indirectlyConnectedColoniesCache =
            PrtsModConcurrency.newSynchronizedSnapshotTreeMap(this.indirectlyConnectedColoniesCache);
        if (!(this.connectionEvents instanceof ConcurrentSkipListMap)) {
            ConcurrentSkipListMap<Integer, Object> events = new ConcurrentSkipListMap<>();
            if (this.connectionEvents != null && !this.connectionEvents.isEmpty()) {
                events.putAll(this.connectionEvents);
            }
            this.connectionEvents = events;
        }
        if (!(this.pendingColonyConnections instanceof ConcurrentHashMap)) {
            this.pendingColonyConnections = this.pendingColonyConnections == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.pendingColonyConnections);
        }
    }
}
