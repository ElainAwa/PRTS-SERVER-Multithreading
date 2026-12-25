/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs Create's KineticNetwork maps with ConcurrentHashMap and guards network topology/stress
 * mutations with per-network instance locks so spatially sharded KineticBlockEntities can tick
 * concurrently without CME or stress-calculation races. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.KineticNetwork", remap = false)
public abstract class PrtsCreateKineticNetworkMixin {

    @Shadow(remap = false)
    public Map<Object, Float> sources;

    @Shadow(remap = false)
    public Map<Object, Float> members;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentKineticMaps(CallbackInfo ci) {
        this.sources = new ConcurrentHashMap<>();
        this.members = new ConcurrentHashMap<>();
    }

    @WrapMethod(method = "initFromTE(FFI)V", remap = false)
    private synchronized void prts$syncInitFromTE(float maxStress, float currentStress, int members,
                                                  Operation<Void> original) {
        original.call(maxStress, currentStress, members);
    }

    @WrapMethod(method = "addSilently(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;FF)V", remap = false)
    private synchronized void prts$syncAddSilently(@Coerce Object be, float lastCapacity, float lastStress,
                                                   Operation<Void> original) {
        original.call(be, lastCapacity, lastStress);
    }

    @WrapMethod(method = "add(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)V", remap = false)
    private synchronized void prts$syncAdd(@Coerce Object be, Operation<Void> original) {
        original.call(be);
    }

    @WrapMethod(method = "remove(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;)V", remap = false)
    private synchronized void prts$syncRemove(@Coerce Object be, Operation<Void> original) {
        original.call(be);
    }

    @WrapMethod(method = "updateCapacityFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;F)V", remap = false)
    private synchronized void prts$syncUpdateCapacityFor(@Coerce Object be, float capacity,
                                                         Operation<Void> original) {
        original.call(be, capacity);
    }

    @WrapMethod(method = "updateStressFor(Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;F)V", remap = false)
    private synchronized void prts$syncUpdateStressFor(@Coerce Object be, float stress,
                                                       Operation<Void> original) {
        original.call(be, stress);
    }

    @WrapMethod(method = "sync()V", remap = false)
    private synchronized void prts$syncNetwork(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateCapacity()V", remap = false)
    private synchronized void prts$syncUpdateCapacity(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateStress()V", remap = false)
    private synchronized void prts$syncUpdateStress(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "updateNetwork()V", remap = false)
    private synchronized void prts$syncUpdateNetwork(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "calculateCapacity()F", remap = false)
    private synchronized float prts$syncCalculateCapacity(Operation<Float> original) {
        return original.call();
    }

    @WrapMethod(method = "calculateStress()F", remap = false)
    private synchronized float prts$syncCalculateStress(Operation<Float> original) {
        return original.call();
    }
}
