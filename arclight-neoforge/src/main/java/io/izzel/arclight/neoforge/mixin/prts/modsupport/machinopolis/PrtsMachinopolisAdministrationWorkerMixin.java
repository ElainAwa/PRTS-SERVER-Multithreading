/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.machinopolis;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Allows PRTS worker threads running colony-isolated MineColonies ticks to update per-colony
 * Machinopolis administration state and guards scheduleCounts against null-colony citizen events. */
@LoadIfMod(modid = "machinopolis", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.machinopolis.administration.Administration", remap = false)
public abstract class PrtsMachinopolisAdministrationWorkerMixin {

    @Inject(
        method = "scheduleCounts(Lcom/minecolonies/api/colony/IColony;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0,
        remap = false
    )
    private static void prts$skipNullColonyScheduleCounts(@Coerce Object colony, CallbackInfo ci) {
        if (colony == null) {
            ci.cancel();
        }
    }

    @WrapOperation(
        method = {
            "progress(Lcom/minecolonies/api/colony/IColony;)Lcom/zanghero/machinopolis/administration/AdministrationProgress;",
            "construction(Lcom/minecolonies/api/eventbus/events/colony/buildings/BuildingConstructionModEvent;)V"
        },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;isSameThread()Z"
        ),
        remap = false
    )
    private static boolean prts$allowWorkerThreadAdministration(
        MinecraftServer server, Operation<Boolean> original) {
        if (original.call(server)) {
            return true;
        }
        return KernelSettings.modParallel()
            && (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread || ModWaveScope.active());
    }
}
