/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Map;
import java.util.UUID;

/** Defers worker-originated Deployer broadcastAllPackageRequest calls that include Create: Factory
 * Controller production patterns to the host post-wave flush so order splitting runs on main thread. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "net.liukrast.deployer.lib.logistics.packagerLink.LogisticsGenericManager",
    priority = 400,
    remap = false
)
public abstract class PrtsCfcDeployerBroadcastWorkerMixin {

    @WrapMethod(
        method = "broadcastAllPackageRequest(Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Ljava/util/UUID;Lcom/simibubi/create/content/logistics/packagerLink/LogisticallyLinkedBehaviour$RequestType;Ljava/util/Map;Ljava/lang/String;)Z",
        remap = false,
        require = 0
    )
    private static boolean prts$deferWorkerPatternGenericBroadcast(
        @Coerce Object order, UUID freqId, @Coerce Object type, Map<?, ?> genericOrders,
        String address, Operation<Boolean> original) {
        if (KernelSettings.modParallel() && order != null) {
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
                if (server != null && !server.isSameThread()
                    && PrtsModConcurrency.containsCfcProductionPattern(order)) {
                    scope.deferWorldSyncAction(
                        () -> original.call(order, freqId, type, genericOrders, address));
                    return true;
                }
            }
        }
        return original.call(order, freqId, type, genericOrders, address);
    }
}
