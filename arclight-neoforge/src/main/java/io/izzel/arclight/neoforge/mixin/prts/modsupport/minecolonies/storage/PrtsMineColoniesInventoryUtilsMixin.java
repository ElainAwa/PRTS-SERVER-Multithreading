/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsWarehouseItemIndex;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/** Eliminates per-call ArrayList and HashSet allocations in InventoryUtils item-count queries and
 * backs building ItemStorage count lookups with an epoch-validated per-building index cache. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.api.util.InventoryUtils", remap = false)
public abstract class PrtsMineColoniesInventoryUtilsMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static final ThreadLocal<ReferenceOpenHashSet<ItemStack>> PRTS_IDENTITY_SEEN =
        ThreadLocal.withInitial(() -> new ReferenceOpenHashSet<>(32));

    @Unique
    private static volatile boolean prts$buildingHandlesResolved;
    @Unique
    private static volatile MethodHandle prts$getColony;
    @Unique
    private static volatile MethodHandle prts$getWorld;
    @Unique
    private static volatile MethodHandle prts$getPosition;
    @Unique
    private static volatile MethodHandle prts$getContainers;
    @Unique
    private static volatile MethodHandle prts$storageGetItem;
    @Unique
    private static volatile MethodHandle prts$storageIgnoreDamage;
    @Unique
    private static volatile MethodHandle prts$storageIgnoreNbt;
    @Unique
    private static volatile MethodHandle prts$rackGetCount;
    @Unique
    private static volatile Class<?> prts$rackClass;

    @Inject(
        method = "getItemCountInItemHandler(Lnet/neoforged/neoforge/items/IItemHandler;Ljava/util/function/Predicate;)I",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$zeroAllocSingleHandlerCount(IItemHandler itemHandler,
                                                         Predicate<ItemStack> predicate,
                                                         CallbackInfoReturnable<Integer> cir) {
        if (!KernelSettings.modParallel() || itemHandler == null || predicate == null) {
            return;
        }
        int count = 0;
        int slots = itemHandler.getSlots();
        for (int slot = 0; slot < slots; slot++) {
            ItemStack stack = itemHandler.getStackInSlot(slot);
            if (!stack.isEmpty() && predicate.test(stack)) {
                count += stack.getCount();
            }
        }
        cir.setReturnValue(count);
    }

    @Inject(
        method = "getItemCountInItemHandlers(Ljava/util/Collection;Ljava/util/function/Predicate;)I",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private static void prts$zeroAllocMultiHandlerCount(Collection<IItemHandler> itemHandlers,
                                                        Predicate<ItemStack> predicate,
                                                        CallbackInfoReturnable<Integer> cir) {
        if (!KernelSettings.modParallel() || predicate == null) {
            return;
        }
        if (itemHandlers == null || itemHandlers.isEmpty()) {
            cir.setReturnValue(0);
            return;
        }
        if (itemHandlers.size() == 1) {
            IItemHandler handler = itemHandlers.iterator().next();
            int count = 0;
            if (handler != null) {
                int slots = handler.getSlots();
                for (int slot = 0; slot < slots; slot++) {
                    ItemStack stack = handler.getStackInSlot(slot);
                    if (!stack.isEmpty() && predicate.test(stack)) {
                        count += stack.getCount();
                    }
                }
            }
            cir.setReturnValue(count);
            return;
        }
        ReferenceOpenHashSet<ItemStack> seen = PRTS_IDENTITY_SEEN.get();
        seen.clear();
        int count = 0;
        try {
            for (IItemHandler handler : itemHandlers) {
                if (handler == null) {
                    continue;
                }
                int slots = handler.getSlots();
                for (int slot = 0; slot < slots; slot++) {
                    ItemStack stack = handler.getStackInSlot(slot);
                    if (!stack.isEmpty() && predicate.test(stack) && seen.add(stack)) {
                        count += stack.getCount();
                    }
                }
            }
        } finally {
            seen.clear();
        }
        cir.setReturnValue(count);
    }

    @WrapMethod(
        method = "hasBuildingEnoughElseCount(Lcom/minecolonies/api/colony/buildings/ICommonBuilding;Lcom/minecolonies/api/crafting/ItemStorage;I)I",
        remap = false)
    private static int prts$cachedHasBuildingEnough(@Coerce Object provider,
                                                    @Coerce Object storage,
                                                    int count,
                                                    Operation<Integer> original) {
        if (!KernelSettings.modParallel() || !PrtsWarehouseItemIndex.isEnabled()
            || provider == null || storage == null || count <= 0) {
            return original.call(provider, storage, count);
        }
        int cached = prts$queryCachedBuildingCount(provider, storage);
        return cached >= 0 ? cached : original.call(provider, storage, count);
    }

    @WrapMethod(
        method = "getCountFromBuilding(Lcom/minecolonies/api/colony/buildings/IBuilding;Lcom/minecolonies/api/crafting/ItemStorage;)I",
        remap = false)
    private static int prts$cachedGetCountFromBuilding(@Coerce Object provider,
                                                       @Coerce Object storage,
                                                       Operation<Integer> original) {
        if (!KernelSettings.modParallel() || !PrtsWarehouseItemIndex.isEnabled()
            || provider == null || storage == null) {
            return original.call(provider, storage);
        }
        int cached = prts$queryCachedBuildingCount(provider, storage);
        return cached >= 0 ? cached : original.call(provider, storage);
    }

    @Unique
    @SuppressWarnings("unchecked")
    private static int prts$queryCachedBuildingCount(Object provider, Object storage) {
        prts$ensureBuildingHandles(provider.getClass().getClassLoader());
        MethodHandle getColony = prts$getColony;
        MethodHandle getWorld = prts$getWorld;
        MethodHandle getPosition = prts$getPosition;
        MethodHandle getContainers = prts$getContainers;
        MethodHandle storageGetItem = prts$storageGetItem;
        MethodHandle storageIgnoreDamage = prts$storageIgnoreDamage;
        MethodHandle storageIgnoreNbt = prts$storageIgnoreNbt;
        MethodHandle rackGetCount = prts$rackGetCount;
        Class<?> rackCls = prts$rackClass;
        if (getColony == null || getWorld == null || getPosition == null || getContainers == null
            || storageGetItem == null || storageIgnoreDamage == null || storageIgnoreNbt == null
            || rackGetCount == null || rackCls == null) {
            return -1;
        }
        try {
            Object colony = getColony.invoke(provider);
            if (colony == null) {
                return -1;
            }
            Object rawWorld = getWorld.invoke(colony);
            if (!(rawWorld instanceof Level world) || world.isClientSide) {
                return -1;
            }
            Object rawPos = getPosition.invoke(provider);
            Object rawContainers = getContainers.invoke(provider);
            if (!(rawPos instanceof BlockPos buildingPos) || !(rawContainers instanceof List<?> rawList)) {
                return -1;
            }
            List<BlockPos> containers = (List<BlockPos>) rawList;
            if (containers.isEmpty()) {
                return 0;
            }
            Object rawItem = storageGetItem.invoke(storage);
            if (!(rawItem instanceof Item item)) {
                return -1;
            }
            boolean ignoreDamage = (boolean) storageIgnoreDamage.invoke(storage);
            boolean ignoreNbt = (boolean) storageIgnoreNbt.invoke(storage);
            PrtsWarehouseItemIndex.BuildingSnapshot snap =
                PrtsWarehouseItemIndex.resolveBuilding(world, buildingPos, containers);
            if (snap == null || !snap.fullyTracked()) {
                return -1;
            }
            PrtsWarehouseItemIndex.StorageCacheKey key =
                new PrtsWarehouseItemIndex.StorageCacheKey(storage, ignoreDamage, ignoreNbt);
            Integer hit = snap.getCachedCount(key);
            if (hit != null) {
                return hit.intValue();
            }
            List<BlockPos> candidates = snap.candidatesForItem(item);
            int total = 0;
            for (int i = 0, n = candidates.size(); i < n; i++) {
                BlockPos pos = candidates.get(i);
                if (world.isLoaded(pos)) {
                    BlockEntity be = world.getBlockEntity(pos);
                    if (be != null && rackCls.isInstance(be)) {
                        total += (int) rackGetCount.invoke(be, storage);
                    }
                }
            }
            snap.putCachedCount(key, total);
            return total;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    @Unique
    private static void prts$ensureBuildingHandles(ClassLoader loader) {
        if (prts$buildingHandlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$buildingHandlesResolved) {
                return;
            }
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> commonBuilding = Class.forName(
                    "com.minecolonies.api.colony.buildings.ICommonBuilding", false, loader);
                Class<?> colony = Class.forName("com.minecolonies.api.colony.IColony", false, loader);
                Class<?> itemStorage = Class.forName("com.minecolonies.api.crafting.ItemStorage", false, loader);
                Class<?> rack = Class.forName("com.minecolonies.core.tileentities.TileEntityRack", false, loader);
                prts$getColony = lookup.findVirtual(commonBuilding, "getColony", MethodType.methodType(colony));
                prts$getWorld = lookup.findVirtual(colony, "getWorld", MethodType.methodType(Level.class));
                prts$getPosition = lookup.findVirtual(commonBuilding, "getPosition", MethodType.methodType(BlockPos.class));
                prts$getContainers = lookup.findVirtual(commonBuilding, "getContainers", MethodType.methodType(List.class));
                prts$storageGetItem = lookup.findVirtual(itemStorage, "getItem", MethodType.methodType(Item.class));
                prts$storageIgnoreDamage = lookup.findVirtual(itemStorage, "ignoreDamageValue", MethodType.methodType(boolean.class));
                prts$storageIgnoreNbt = lookup.findVirtual(itemStorage, "ignoreNBT", MethodType.methodType(boolean.class));
                prts$rackGetCount = lookup.findVirtual(rack, "getCount", MethodType.methodType(int.class, itemStorage));
                prts$rackClass = rack;
            } catch (Throwable ignored) {
                prts$getColony = null;
                prts$getWorld = null;
                prts$getPosition = null;
                prts$getContainers = null;
                prts$storageGetItem = null;
                prts$storageIgnoreDamage = null;
                prts$storageIgnoreNbt = null;
                prts$rackGetCount = null;
                prts$rackClass = null;
            } finally {
                prts$buildingHandlesResolved = true;
            }
        }
    }
}
