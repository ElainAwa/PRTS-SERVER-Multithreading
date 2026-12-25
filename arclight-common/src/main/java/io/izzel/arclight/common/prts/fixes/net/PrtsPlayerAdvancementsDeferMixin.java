/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Defers custom CriterionTrigger advancement awards invoked on parallel worker threads back to
 * deterministic server-thread settlement so non-SimpleCriterionTrigger mods cannot race PlayerAdvancements. */
@Mixin(PlayerAdvancements.class)
public abstract class PrtsPlayerAdvancementsDeferMixin {

    @Shadow
    public abstract boolean award(AdvancementHolder advancement, String criterionKey);

    @Inject(method = "award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferWorkerAdvancementAward(AdvancementHolder advancement, String criterionKey,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if ((PlayerRegionParallelRuntime.isWorkerActive() || OwnerWorkerSideEffects.active()
                || ModWaveScope.active())
            && ModWaveScope.deferOnActiveWorkerScope(() -> this.award(advancement, criterionKey))) {
            cir.setReturnValue(false);
        }
    }
}
