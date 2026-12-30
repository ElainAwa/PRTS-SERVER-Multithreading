/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Backs SubLevelContainer.allSubLevels with CopyOnWriteArrayList and subLevelsByUUID with
 * ConcurrentHashMap so parallel workers read immutable SubLevel snapshots lock-free and
 * processSubLevelRemovals never mutates the list it is iterating.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.sable.api.sublevel.SubLevelContainer", remap = false)
public abstract class PrtsSableContainerSnapshotMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private List<Object> allSubLevels;

    @Shadow(remap = false)
    @Mutable
    @Final
    private Map<UUID, Object> subLevelsByUUID;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentSnapshots(CallbackInfo ci) {
        this.allSubLevels = new CopyOnWriteArrayList<>(this.allSubLevels);
        this.subLevelsByUUID = new ConcurrentHashMap<>(this.subLevelsByUUID);
    }
}
