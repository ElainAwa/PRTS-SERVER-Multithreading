/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.List;
import java.util.UUID;

/** Serializes SharedPackagePool SavedData mutations and reads across parallel Create repackager
 * and item vault islands under a shared monitor to prevent HashMap/ArrayDeque corruption. */
@LoadIfMod(modid = "goddamnrepackager", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.github.goddamnrepackager.SharedPackagePool", remap = false)
public abstract class PrtsGodDamnRepackagerPoolConcurrentMixin {

    @WrapMethod(method = "save(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", remap = false)
    private CompoundTag prts$syncSave(CompoundTag tag, HolderLookup.Provider registries,
                                      Operation<CompoundTag> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(tag, registries);
        }
    }

    @WrapMethod(method = "deposit(Ljava/util/UUID;Ljava/util/List;)V", remap = false)
    private void prts$syncDeposit(UUID vaultId, List<?> packages, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId, packages);
        }
    }

    @Coerce
    @WrapMethod(method = "poll(Ljava/util/UUID;)Lcom/simibubi/create/content/logistics/BigItemStack;", remap = false)
    private Object prts$syncPoll(UUID vaultId, Operation<Object> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(vaultId);
        }
    }

    @WrapMethod(method = "pending(Ljava/util/UUID;)I", remap = false)
    private int prts$syncPending(UUID vaultId, Operation<Integer> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(vaultId);
        }
    }

    @WrapMethod(method = "drainAndDrop(Ljava/util/UUID;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V", remap = false)
    private void prts$syncDrainAndDrop(UUID vaultId, Level level, BlockPos pos, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId, level, pos);
        }
    }

    @WrapMethod(method = "drainAndDropFraction(Ljava/util/UUID;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;I)V", remap = false)
    private void prts$syncDrainAndDropFraction(UUID vaultId, Level level, BlockPos pos, int count,
                                               Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId, level, pos, count);
        }
    }

    @WrapMethod(method = "noteMergeParticipant(Ljava/util/UUID;)V", remap = false)
    private void prts$syncNoteMergeParticipant(UUID vaultId, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId);
        }
    }

    @WrapMethod(method = "resolveMergeWinner(Lcom/github/goddamnrepackager/PartialOrderTracker;)Ljava/util/UUID;", remap = false)
    private UUID prts$syncResolveMergeWinner(@Coerce Object tracker, Operation<UUID> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(tracker);
        }
    }
}
