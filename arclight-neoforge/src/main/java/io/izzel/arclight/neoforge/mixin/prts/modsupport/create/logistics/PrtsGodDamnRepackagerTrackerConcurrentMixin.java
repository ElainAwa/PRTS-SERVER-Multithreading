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

/** Serializes PartialOrderTracker SavedData mutations and reads across parallel Create repackager
 * and item vault islands under the shared GodDamnRepackager monitor. */
@LoadIfMod(modid = "goddamnrepackager", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.github.goddamnrepackager.PartialOrderTracker", remap = false)
public abstract class PrtsGodDamnRepackagerTrackerConcurrentMixin {

    @WrapMethod(method = "save(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/nbt/CompoundTag;", remap = false)
    private CompoundTag prts$syncSave(CompoundTag tag, HolderLookup.Provider registries,
                                      Operation<CompoundTag> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(tag, registries);
        }
    }

    @Coerce
    @WrapMethod(method = "get(Ljava/util/UUID;I)Lcom/github/goddamnrepackager/PartialOrderTracker$TrackedOrder;", remap = false)
    private Object prts$syncGet(UUID vaultId, int orderId, Operation<Object> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            return original.call(vaultId, orderId);
        }
    }

    @WrapMethod(
        method = "update(Ljava/util/UUID;ILcom/simibubi/create/content/logistics/packager/InventorySummary;Ljava/util/List;Lcom/simibubi/create/content/logistics/stockTicker/PackageOrderWithCrafts;Ljava/lang/String;)V",
        remap = false)
    private void prts$syncUpdate(UUID vaultId, int orderId, @Coerce Object summary, List<?> boxes,
                                 @Coerce Object orderContext, String address, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId, orderId, summary, boxes, orderContext, address);
        }
    }

    @WrapMethod(method = "forget(Ljava/util/UUID;I)V", remap = false)
    private void prts$syncForget(UUID vaultId, int orderId, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId, orderId);
        }
    }

    @WrapMethod(method = "migrateKey(Ljava/util/UUID;Ljava/util/UUID;)V", remap = false)
    private void prts$syncMigrateKey(UUID fromId, UUID toId, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(fromId, toId);
        }
    }

    @WrapMethod(method = "noteMergeParticipant(Ljava/util/UUID;)V", remap = false)
    private void prts$syncNoteMergeParticipant(UUID vaultId, Operation<Void> original) {
        synchronized (PrtsModConcurrency.GODDAMN_REPACKAGER_LOCK) {
            original.call(vaultId);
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
}
