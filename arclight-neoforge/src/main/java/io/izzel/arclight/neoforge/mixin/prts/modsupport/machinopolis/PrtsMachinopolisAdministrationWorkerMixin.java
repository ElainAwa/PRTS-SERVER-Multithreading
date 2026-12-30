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

/** Allows PRTS worker threads running colony-isolated MineColonies ticks to update per-colony
 * Machinopolis administration progress and construction handlers instead of dropping events. */
@LoadIfMod(modid = "machinopolis", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.machinopolis.administration.Administration", remap = false)
public abstract class PrtsMachinopolisAdministrationWorkerMixin {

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
