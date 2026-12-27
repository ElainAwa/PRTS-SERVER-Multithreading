/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/** Synchronizes InventorySummary accessors and mutators on the summary instance, uses monotonic
 * ordered dual locking in add(InventorySummary) to eliminate deep-copy overhead without ABBA
 * deadlock, and returns snapshot lists from getStacks/getStacksByCount so callers never CME. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.packager.InventorySummary", remap = false)
public abstract class PrtsCreateInventorySummaryConcurrentMixin
    implements PrtsModConcurrency.OrderedLockIdBridge {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$copyResolved;
    @Unique
    private static volatile MethodHandle prts$copyHandle;

    @Unique
    private final long prts$lockId = PrtsModConcurrency.nextSummaryLockId();

    @Shadow(remap = false)
    private List<Object> stacksByCount;

    @Override
    public long prts$orderedLockId() {
        return this.prts$lockId;
    }

    @WrapMethod(method = "add(Lcom/simibubi/create/content/logistics/packager/InventorySummary;)V", remap = false)
    private void prts$syncAddSummary(@Coerce Object other, Operation<Void> original) {
        if (other == null) {
            return;
        }
        if (other != this && other instanceof PrtsModConcurrency.OrderedLockIdBridge otherLock) {
            long otherId = otherLock.prts$orderedLockId();
            Object first = this.prts$lockId < otherId ? this : other;
            Object second = first == this ? other : this;
            synchronized (first) {
                synchronized (second) {
                    original.call(other);
                    this.stacksByCount = null;
                }
            }
            return;
        }
        prts$ensureCopyHandle(this.getClass());
        MethodHandle copy = prts$copyHandle;
        Object snapshot = other;
        if (copy != null) {
            try {
                snapshot = copy.invokeExact(other);
            } catch (RuntimeException | Error ex) {
                throw ex;
            } catch (Throwable ignored) {
                snapshot = other;
            }
        }
        synchronized (this) {
            original.call(snapshot);
            this.stacksByCount = null;
        }
    }

    @WrapMethod(method = "add(Lnet/minecraft/world/item/ItemStack;I)V", remap = false)
    private void prts$syncAdd(ItemStack stack, int count, Operation<Void> original) {
        synchronized (this) {
            original.call(stack, count);
            this.stacksByCount = null;
        }
    }

    @WrapOperation(
        method = "add(Lnet/minecraft/world/item/ItemStack;I)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getMaxStackSize()I"
        ),
        remap = false,
        require = 0
    )
    private int prts$skipMaxStackLookupForSingleItem(ItemStack stack, Operation<Integer> original) {
        if (stack.getCount() <= 1) {
            return 1;
        }
        return original.call(stack);
    }

    @WrapMethod(method = "erase(Lnet/minecraft/world/item/ItemStack;)Z", remap = false)
    private boolean prts$syncErase(ItemStack stack, Operation<Boolean> original) {
        synchronized (this) {
            boolean removed = original.call(stack);
            if (removed) {
                this.stacksByCount = null;
            }
            return removed;
        }
    }

    @WrapMethod(method = "getCountOf(Lnet/minecraft/world/item/ItemStack;)I", remap = false)
    private int prts$syncGetCountOf(ItemStack stack, Operation<Integer> original) {
        synchronized (this) {
            return original.call(stack);
        }
    }

    @WrapMethod(method = "getTotalOfMatching(Ljava/util/function/Predicate;)I", remap = false)
    private int prts$syncGetTotalOfMatching(Predicate<ItemStack> filter, Operation<Integer> original) {
        synchronized (this) {
            return original.call(filter);
        }
    }

    @WrapMethod(method = "getTotalCount()I", remap = false)
    private int prts$syncGetTotalCount(Operation<Integer> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @WrapMethod(method = "getStacks()Ljava/util/List;", remap = false)
    private List<Object> prts$syncGetStacks(Operation<List<Object>> original) {
        synchronized (this) {
            List<Object> list = original.call();
            return list == null || list.isEmpty() ? Collections.emptyList() : new ArrayList<>(list);
        }
    }

    @WrapMethod(method = "getStacksByCount()Ljava/util/List;", remap = false)
    private List<Object> prts$syncGetStacksByCount(Operation<List<Object>> original) {
        synchronized (this) {
            List<Object> list = original.call();
            return list == null || list.isEmpty() ? Collections.emptyList() : new ArrayList<>(list);
        }
    }

    @WrapMethod(method = "copy()Lcom/simibubi/create/content/logistics/packager/InventorySummary;", remap = false)
    @Coerce
    private Object prts$syncCopy(Operation<Object> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @WrapMethod(method = "isEmpty()Z", remap = false)
    private boolean prts$syncIsEmpty(Operation<Boolean> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @Unique
    private static void prts$ensureCopyHandle(Class<?> summaryClass) {
        if (prts$copyResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$copyResolved) {
                return;
            }
            try {
                prts$copyHandle = MethodHandles.publicLookup()
                    .unreflect(summaryClass.getMethod("copy"))
                    .asType(MethodType.methodType(Object.class, Object.class));
            } catch (Throwable ignored) {
                prts$copyHandle = null;
            } finally {
                prts$copyResolved = true;
            }
        }
    }
}
