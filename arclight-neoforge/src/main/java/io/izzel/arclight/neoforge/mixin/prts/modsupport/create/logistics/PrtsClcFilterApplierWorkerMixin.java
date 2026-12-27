/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Defers Logistics Control FilterApplier.applyFromBox during parallel packager unwrapping to the
 * host post-wave flush so remote FilteringBehaviour updates and FilterLink targets never race. */
@LoadIfMod(modid = "createlogisticscontrol", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "io.github.nbcss.logisticscontrol.link.FilterApplier", remap = false)
public abstract class PrtsClcFilterApplierWorkerMixin {

    @WrapMethod(
        method = "applyFromBox(Lcom/simibubi/create/content/logistics/packager/PackagerBlockEntity;Lnet/minecraft/world/item/ItemStack;)V",
        remap = false
    )
    private static void prts$deferOffThreadFilterApply(
        @Coerce Object packager, ItemStack box, Operation<Void> original) {
        if (!KernelSettings.modParallel()) {
            original.call(packager, box);
            return;
        }
        ModWaveScope scope = ModWaveScope.current();
        if (scope != null || Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null || !server.isSameThread()) {
                ItemStack boxCopy = box == null ? ItemStack.EMPTY : box.copy();
                if (scope != null) {
                    scope.deferWorldSyncAction(
                        () -> prts$applyIfPackagerAlive(packager, boxCopy, original));
                    return;
                }
                if (server != null) {
                    server.execute(
                        () -> prts$applyIfPackagerAlive(packager, boxCopy, original));
                    return;
                }
            }
        }
        original.call(packager, box);
    }

    @Unique
    private static void prts$applyIfPackagerAlive(
        Object packager, ItemStack boxCopy, Operation<Void> original) {
        if (packager instanceof BlockEntity be && (be.isRemoved() || be.getLevel() == null)) {
            return;
        }
        original.call(packager, boxCopy);
    }
}
