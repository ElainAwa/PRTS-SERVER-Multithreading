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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs MineColonies CitizenManager's citizen map with ConcurrentHashMap so concurrent citizen
 * lookups and registrations across sharded colony cells stay thread-safe. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.managers.CitizenManager", remap = false)
public abstract class PrtsMineColoniesCitizenManagerMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Integer, Object> citizens;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentCitizensMap(CallbackInfo ci) {
        this.citizens = this.citizens == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.citizens);
    }
}
