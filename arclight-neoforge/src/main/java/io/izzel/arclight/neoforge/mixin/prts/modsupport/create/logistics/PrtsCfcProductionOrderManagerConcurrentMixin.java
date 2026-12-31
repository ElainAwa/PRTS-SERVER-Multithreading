/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.UUID;

/** Serializes ProductionOrderManager map reads and mutations on its singleton instance so
 * FactoryControllerBlockEntity islands can run in parallel across spatial workers safely. */
@LoadIfMod(modid = "createfactorycontroller", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "io.github.nbcss.createfactorycontroller.content.production.ProductionOrderManager",
    remap = false
)
public abstract class PrtsCfcProductionOrderManagerConcurrentMixin {

    @WrapMethod(method = "externalDemand(Ljava/util/UUID;Ljava/util/UUID;)I", remap = false, require = 0)
    private synchronized int prts$syncExternalDemand(UUID networkId, UUID gaugeId,
                                                     Operation<Integer> original) {
        return original.call(networkId, gaugeId);
    }

    @WrapMethod(
        method = "invalidateTasksFor(Lnet/minecraft/server/MinecraftServer;Ljava/util/UUID;Ljava/util/UUID;)V",
        remap = false,
        require = 0)
    private synchronized void prts$syncInvalidateTasksFor(MinecraftServer server, UUID networkId,
                                                          UUID gaugeId, Operation<Void> original) {
        original.call(server, networkId, gaugeId);
    }

    @WrapMethod(
        method = "addOrder(Lio/github/nbcss/createfactorycontroller/content/production/ProductionOrder;)V",
        remap = false,
        require = 0)
    private synchronized void prts$syncAddOrder(@Coerce Object order, Operation<Void> original) {
        original.call(order);
    }

    @WrapMethod(method = "removeOrder(I)V", remap = false, require = 0)
    private synchronized void prts$syncRemoveOrder(int orderId, Operation<Void> original) {
        original.call(orderId);
    }

    @WrapMethod(method = "freshOrderId()I", remap = false, require = 0)
    private synchronized int prts$syncFreshOrderId(Operation<Integer> original) {
        return original.call();
    }

    @WrapMethod(method = "tick(Lnet/minecraft/server/MinecraftServer;)V", remap = false, require = 0)
    private synchronized void prts$syncTick(MinecraftServer server, Operation<Void> original) {
        original.call(server);
    }
}
