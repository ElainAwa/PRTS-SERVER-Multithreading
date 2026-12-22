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

/**
 * Marks colony building extensions dirty after ColonyPathingEdition crop-rotation messages update
 * server-side farm-field state so clients stay synchronized with assigned seeds and seasons.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "colonypathingedition", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = {
    "com.arxyt.colonypathingedition.core.message.CropRotationSeedUpdateMessage",
    "com.arxyt.colonypathingedition.core.message.CropRotationSeasonCountMessage",
    "com.arxyt.colonypathingedition.core.message.CropRotationLengthUpdateMessage",
    "com.arxyt.colonypathingedition.core.message.CropRotationCurrentSeasonMessage",
    "com.arxyt.colonypathingedition.core.message.CropRotationCurrentDayMessage",
    "com.arxyt.colonypathingedition.core.message.CropRotationAdvanceDayMessage"
}, remap = false)
public abstract class PrtsMineColoniesCropRotationSyncMixin {

    @Inject(method = "onExecute", at = @At("TAIL"), remap = false)
    private void prts$syncCropRotationUpdate(
        @Coerce Object context, ServerPlayer player, @Coerce Object colony, CallbackInfo ci) {
        PrtsMineColoniesFarmSupport.markBuildingExtensionsDirty(colony);
    }
}
