/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.minecolonies;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsMineColoniesFarmSupport;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks colony building extensions dirty after MineColonies updates a farm field seed. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.network.messages.server.colony.building.fields.FarmFieldUpdateSeedMessage", remap = false)
public abstract class PrtsMineColoniesFarmSeedSyncMixin {

    @Inject(method = "onExecute", at = @At("TAIL"), remap = false)
    private void prts$syncFarmSeedUpdate(
        @Coerce Object context, ServerPlayer player, @Coerce Object colony, CallbackInfo ci) {
        PrtsMineColoniesFarmSupport.markBuildingExtensionsDirty(colony);
    }
}
