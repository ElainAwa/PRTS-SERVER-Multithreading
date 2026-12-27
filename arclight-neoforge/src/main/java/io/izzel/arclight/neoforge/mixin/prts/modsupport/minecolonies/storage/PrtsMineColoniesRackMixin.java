/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.storage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.common.prts.support.PrtsWarehouseItemIndex;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicLong;

/** Publishes TileEntityRack.content via a copy-on-write snapshot so concurrent warehouse/citizen
 * readers stay lock-free, avoids holding locks across world callbacks, and maintains monotonic rack
 * versions plus distinct-item sets for O(1) warehouse and building inventory indexing. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.tileentities.TileEntityRack", remap = false)
public abstract class PrtsMineColoniesRackMixin implements PrtsWarehouseItemIndex.RackIndexBridge {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static final AtomicLong PRTS_RACK_VERSION_SEQ = new AtomicLong(1L);

    static {
        RegionEntityBatchRuntime.registerWorldEvictListener(PrtsWarehouseItemIndex::clearWorld);
    }

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile MethodHandle prts$itemStorageCtor;
    @Unique
    private static volatile MethodHandle prts$getInventoryHandle;

    @Mutable
    @Final
    @Shadow(remap = false)
    private Object2IntMap<Object> content;

    @Shadow(remap = false)
    private int freeSlots;

    @Unique
    private final Object prts$slotReadLock = new Object();

    @Unique
    private volatile long prts$rackVersion = PRTS_RACK_VERSION_SEQ.incrementAndGet();

    @Unique
    private volatile Item[] prts$distinctItems = PrtsWarehouseItemIndex.EMPTY_ITEMS;

    @Unique
    private volatile boolean prts$indexTracked;

    @Override
    public long prts$rackVersion() {
        return this.prts$rackVersion;
    }

    @Override
    public Object[] prts$distinctItemKeys() {
        return this.prts$distinctItems;
    }

    @Override
    public boolean prts$isIndexTracked() {
        return this.prts$indexTracked;
    }

    @Override
    public void prts$onLevelAttached(Level level) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (this.prts$indexTracked) {
            PrtsWarehouseItemIndex.onRackContentUpdated(level, self.getBlockPos(),
                this.prts$rackVersion, this.prts$distinctItems);
        } else {
            PrtsWarehouseItemIndex.onRackUntracked(level, self.getBlockPos(), this.prts$rackVersion);
        }
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useCowRackContent(CallbackInfo ci) {
        this.content = PrtsModConcurrency.newCopyOnWriteObject2IntMap(this.content);
        this.prts$indexTracked = this.content instanceof PrtsModConcurrency.CopyOnWriteObject2IntMap;
    }

    @Inject(method = "upgradeRackSize()V", at = @At("RETURN"), remap = false)
    private void prts$bumpVersionOnUpgrade(CallbackInfo ci) {
        long ver = PRTS_RACK_VERSION_SEQ.incrementAndGet();
        this.prts$rackVersion = ver;
        BlockEntity self = (BlockEntity) (Object) this;
        PrtsWarehouseItemIndex.onRackVersionBumped(self.getLevel(), self.getBlockPos(), ver);
    }

    @Inject(method = "setRemoved()V", at = @At("RETURN"), remap = false)
    private void prts$evictRackOnRemoved(CallbackInfo ci) {
        long ver = PRTS_RACK_VERSION_SEQ.incrementAndGet();
        this.prts$rackVersion = ver;
        this.prts$distinctItems = PrtsWarehouseItemIndex.EMPTY_ITEMS;
        BlockEntity self = (BlockEntity) (Object) this;
        PrtsWarehouseItemIndex.onRackRemoved(self.getLevel(), self.getBlockPos(), ver);
    }

    @WrapMethod(method = "updateContent()V", remap = false)
    private void prts$rebuildContentSnapshot(Operation<Void> original) {
        if (!(this.content instanceof PrtsModConcurrency.CopyOnWriteObject2IntMap<Object> cowMap)) {
            original.call();
            prts$publishFallbackVersion();
            return;
        }
        prts$ensureHandles(((Object) this).getClass());
        MethodHandle ctor = prts$itemStorageCtor;
        MethodHandle getInv = prts$getInventoryHandle;
        if (ctor == null || getInv == null) {
            synchronized (this.prts$slotReadLock) {
                original.call();
            }
            prts$publishFallbackVersion();
            return;
        }
        IItemHandler inv;
        try {
            Object raw = getInv.invoke((Object) this);
            inv = raw instanceof IItemHandler h ? h : null;
        } catch (Throwable ignored) {
            original.call();
            prts$publishFallbackVersion();
            return;
        }
        Object2IntOpenHashMap<Object> nextMap = new Object2IntOpenHashMap<>();
        ReferenceOpenHashSet<Item> distinctSet = null;
        int nextFreeSlots = 0;
        boolean fallback = false;
        long publishedVersion = 0L;
        Item[] publishedItems = PrtsWarehouseItemIndex.EMPTY_ITEMS;
        synchronized (this.prts$slotReadLock) {
            if (inv != null) {
                int slots = inv.getSlots();
                for (int slot = 0; slot < slots; slot++) {
                    ItemStack stack = inv.getStackInSlot(slot);
                    if (stack == null || stack.isEmpty()) {
                        nextFreeSlots++;
                        continue;
                    }
                    Object storage;
                    try {
                        storage = ctor.invoke(stack.copy());
                    } catch (Throwable ignored) {
                        fallback = true;
                        break;
                    }
                    nextMap.addTo(storage, stack.getCount());
                    if (distinctSet == null) {
                        distinctSet = new ReferenceOpenHashSet<>(4);
                    }
                    distinctSet.add(stack.getItem());
                }
            }
            if (!fallback) {
                cowMap.replaceSnapshot(nextMap);
                this.freeSlots = nextFreeSlots;
                publishedItems = distinctSet == null || distinctSet.isEmpty()
                    ? PrtsWarehouseItemIndex.EMPTY_ITEMS
                    : distinctSet.toArray(PrtsWarehouseItemIndex.EMPTY_ITEMS);
                publishedVersion = PRTS_RACK_VERSION_SEQ.incrementAndGet();
                this.prts$distinctItems = publishedItems;
                this.prts$rackVersion = publishedVersion;
                this.prts$indexTracked = true;
            }
        }
        if (fallback) {
            original.call();
            prts$publishFallbackVersion();
            return;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        PrtsWarehouseItemIndex.onRackContentUpdated(self.getLevel(), self.getBlockPos(), publishedVersion, publishedItems);
    }

    @Unique
    private void prts$publishFallbackVersion() {
        long ver = PRTS_RACK_VERSION_SEQ.incrementAndGet();
        this.prts$indexTracked = false;
        this.prts$rackVersion = ver;
        BlockEntity self = (BlockEntity) (Object) this;
        PrtsWarehouseItemIndex.onRackUntracked(self.getLevel(), self.getBlockPos(), ver);
    }

    @Unique
    private static void prts$ensureHandles(Class<?> rackClass) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                ClassLoader loader = rackClass.getClassLoader();
                Class<?> storageClass = Class.forName(
                    "com.minecolonies.api.crafting.ItemStorage", false, loader);
                prts$itemStorageCtor = MethodHandles.publicLookup().findConstructor(
                    storageClass, MethodType.methodType(void.class, ItemStack.class));
                prts$getInventoryHandle = MethodHandles.publicLookup().unreflect(
                    rackClass.getMethod("getInventory"));
            } catch (Throwable ignored) {
                prts$itemStorageCtor = null;
                prts$getInventoryHandle = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }
}
