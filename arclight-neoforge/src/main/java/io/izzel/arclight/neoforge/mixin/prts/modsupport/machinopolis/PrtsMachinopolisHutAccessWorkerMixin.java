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

/** Allows PRTS worker threads executing MineColonies citizens to resolve loaded hut block entities
 * in Machinopolis instead of returning null and freezing EntityAIArtilleryman in INIT state. */
@LoadIfMod(modid = "machinopolis", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.machinopolis.compat.minecolonies.HutAccess", remap = false)
public abstract class PrtsMachinopolisHutAccessWorkerMixin {

    @WrapOperation(
        method = "loaded(Lcom/minecolonies/api/colony/buildings/IBuilding;)Lcom/minecolonies/api/tileentities/AbstractTileEntityColonyBuilding;",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;isSameThread()Z"
        ),
        remap = false
    )
    private static boolean prts$allowWorkerThreadHutAccess(
        MinecraftServer server, Operation<Boolean> original) {
        if (original.call(server)) {
            return true;
        }
        return KernelSettings.modParallel()
            && (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread || ModWaveScope.active());
    }
}
