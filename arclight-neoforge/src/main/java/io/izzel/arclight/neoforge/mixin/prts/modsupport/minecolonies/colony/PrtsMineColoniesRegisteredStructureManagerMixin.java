/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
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

/** Backs RegisteredStructureManager mutable extension and building lists with concurrent structures
 * so sharded citizen ticks inside one colony never hit CME on shared building lookups. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.managers.RegisteredStructureManager", remap = false)
public abstract class PrtsMineColoniesRegisteredStructureManagerMixin {

    @Shadow(remap = false)
    private List<Object> pendingPrestigeCalc;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Object, Object> buildingExtensions;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> wareHouses;

    @Mutable
    @Final
    @Shadow(remap = false)
    private List<Object> mysticalSites;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentStructureCollections(CallbackInfo ci) {
        this.pendingPrestigeCalc = this.pendingPrestigeCalc == null
            ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.pendingPrestigeCalc);
        this.buildingExtensions = this.buildingExtensions == null
            ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.buildingExtensions);
        this.wareHouses = this.wareHouses == null
            ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.wareHouses);
        this.mysticalSites = this.mysticalSites == null
            ? new CopyOnWriteArrayList<>() : new CopyOnWriteArrayList<>(this.mysticalSites);
    }
}
