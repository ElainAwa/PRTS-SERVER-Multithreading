/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.navigation;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.NavigationSpanStage;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Behaviour: the host runs the extracted navigation stage through one entry, so the host method
 * and any later owner driver share one implementation. The host frame and the successor stay
 * unchanged; the stage runs on the calling thread and never starts a worker. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(Mob.class)
public abstract class PrtsMobNavigationSpanMixin {

    @WrapOperation(method = "serverAiStep",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;tick()V"))
    private void prts$navigationSpan(PathNavigation navigation, Operation<Void> original) {
        NavigationSpanStage.run(navigation);
    }
}
