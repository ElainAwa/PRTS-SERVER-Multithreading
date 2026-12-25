/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.colony;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Synchronizes leaf StatisticsManager operations per instance so inner Int2IntLinkedOpenHashMap
 * buckets and dirtyStats stay race-free across concurrent citizen stat increments and syncs. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.colony.managers.StatisticsManager", remap = false)
public abstract class PrtsMineColoniesStatisticsManagerMixin {

    @Mutable
    @Final
    @Shadow(remap = false)
    private Map<String, Object> stats;

    @Shadow(remap = false)
    private Set<String> dirtyStats;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentStatContainers(CallbackInfo ci) {
        this.stats = this.stats == null ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.stats);
        Set<String> nextDirty = ConcurrentHashMap.newKeySet();
        if (this.dirtyStats != null) {
            nextDirty.addAll(this.dirtyStats);
        }
        this.dirtyStats = nextDirty;
    }

    @WrapMethod(method = "incrementBy(Ljava/lang/String;II)V", remap = false)
    private synchronized void prts$syncIncrementBy(String id, int qty, int day, Operation<Void> original) {
        original.call(id, qty, day);
    }

    @WrapMethod(method = "getStatTotal(Ljava/lang/String;)I", remap = false)
    private synchronized int prts$syncGetStatTotal(String id, Operation<Integer> original) {
        return original.call(id);
    }

    @WrapMethod(method = "getStatsInPeriod(Ljava/lang/String;II)I", remap = false)
    private synchronized int prts$syncGetStatsInPeriod(String id, int startDay, int endDay,
                                                       Operation<Integer> original) {
        return original.call(id, startDay, endDay);
    }

    @WrapMethod(method = "clear()V", remap = false)
    private synchronized void prts$syncClear(Operation<Void> original) {
        original.call();
    }

    @WrapMethod(method = "serialize(Lnet/minecraft/network/RegistryFriendlyByteBuf;Z)V", remap = false)
    private synchronized void prts$syncSerialize(RegistryFriendlyByteBuf buf, boolean fullSync,
                                                 Operation<Void> original) {
        original.call(buf, fullSync);
    }

    @WrapMethod(method = "deserialize(Lnet/minecraft/network/RegistryFriendlyByteBuf;)V", remap = false)
    private synchronized void prts$syncDeserialize(RegistryFriendlyByteBuf buf, Operation<Void> original) {
        original.call(buf);
    }

    @WrapMethod(method = "writeToNBT(Lnet/minecraft/nbt/CompoundTag;)V", remap = false)
    private synchronized void prts$syncWriteToNBT(CompoundTag compound, Operation<Void> original) {
        original.call(compound);
    }

    @WrapMethod(method = "readFromNBT(Lnet/minecraft/nbt/CompoundTag;)V", remap = false)
    private synchronized void prts$syncReadFromNBT(CompoundTag compound, Operation<Void> original) {
        original.call(compound);
    }
}
