/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;

/** Backs WorkManager.workOrders with ConcurrentSkipListMap for lock-free reads and synchronizes
 * mutating entry points so concurrent miners cannot race on topWorkOrderId allocation or removals. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.workorders.WorkManager", remap = false)
public abstract class PrtsMineColoniesWorkManagerMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<Integer, Object> workOrders;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentWorkOrders(CallbackInfo ci) {
        if (this.workOrders instanceof ConcurrentSkipListMap) {
            return;
        }
        ConcurrentSkipListMap<Integer, Object> next = new ConcurrentSkipListMap<>();
        if (this.workOrders != null && !this.workOrders.isEmpty()) {
            next.putAll(this.workOrders);
        }
        this.workOrders = next;
    }

    @WrapMethod(
        method = "addWorkOrder(Lcom/minecolonies/api/colony/workorders/IServerWorkOrder;Z)V",
        remap = false
    )
    private void prts$syncAddWorkOrder(
        @Coerce Object order, boolean readingFromNbt, Operation<Void> original) {
        synchronized (this) {
            original.call(order, readingFromNbt);
        }
    }

    @WrapMethod(method = "removeWorkOrder(I)V", remap = false)
    private void prts$syncRemoveWorkOrder(int orderId, Operation<Void> original) {
        synchronized (this) {
            original.call(orderId);
        }
    }

    @WrapMethod(method = "onColonyTick(Lcom/minecolonies/api/colony/IColony;)V", remap = false)
    private void prts$syncOnColonyTick(@Coerce Object colony, Operation<Void> original) {
        synchronized (this) {
            original.call(colony);
        }
    }

    @WrapMethod(method = "clearWorkForCitizen(Lcom/minecolonies/api/colony/ICitizenData;)V", remap = false)
    private void prts$syncClearWorkForCitizen(@Coerce Object citizen, Operation<Void> original) {
        synchronized (this) {
            original.call(citizen);
        }
    }

    @WrapMethod(method = "read(Lnet/minecraft/nbt/CompoundTag;)V", remap = false)
    private void prts$syncRead(CompoundTag compound, Operation<Void> original) {
        synchronized (this) {
            original.call(compound);
        }
    }
}
