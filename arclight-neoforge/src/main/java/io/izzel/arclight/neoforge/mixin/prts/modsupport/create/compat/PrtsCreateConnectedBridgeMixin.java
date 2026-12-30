/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/** Makes Create: Connected InventoryBridgeBlockEntity recursion guard thread-local and
 * automatically refreshes cached wrapper capabilities when either observed target changes. */
@LoadIfMod(modid = "create_connected", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.hlysine.create_connected.content.inventorybridge.InventoryBridgeBlockEntity",
    remap = false
)
public abstract class PrtsCreateConnectedBridgeMixin
    implements PrtsModConcurrency.ConnectedInventoryRefreshBridge {

    @Unique
    private static final ThreadLocal<int[]> PRTS_RECURSION_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    @Unique
    private static final ThreadLocal<int[]> PRTS_REFRESH_DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    @Shadow(remap = false)
    protected IItemHandler itemCapability;

    @Shadow(remap = false)
    private boolean handlerDirty;

    @Shadow(remap = false)
    private IItemHandler getNegativeHandler() {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private IItemHandler getPositiveHandler() {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private IItemHandler refreshCapability() {
        throw new AssertionError();
    }

    @Unique
    private final ReentrantLock prts$capLock = new ReentrantLock();

    @Unique
    private volatile IItemHandler prts$wrappedNegative;

    @Unique
    private volatile IItemHandler prts$wrappedPositive;

    @Unique
    private volatile boolean prts$hasWrappedDelegates;

    @Unique
    private boolean prts$refreshing;

    @Unique
    private int prts$updateConnectedDepth;

    @WrapMethod(
        method = "preventRecursion(Ljava/util/function/Supplier;Ljava/lang/Object;)Ljava/lang/Object;",
        remap = false
    )
    private static <T> T prts$threadLocalPreventRecursion(
        Supplier<T> supplier, T fallback, Operation<T> original) {
        int[] depth = PRTS_RECURSION_DEPTH.get();
        if (depth[0] > 0) {
            return fallback;
        }
        depth[0] = 1;
        try {
            return supplier.get();
        } finally {
            depth[0] = 0;
        }
    }

    @WrapMethod(method = "updateConnectedInventory()V", remap = false)
    private void prts$syncUpdateConnectedInventory(Operation<Void> original) {
        this.prts$updateConnectedDepth++;
        try {
            original.call();
        } finally {
            this.prts$updateConnectedDepth--;
        }
        if (this.prts$updateConnectedDepth == 0) {
            BlockEntity self = (BlockEntity) (Object) this;
            Level level = self.getLevel();
            if (level != null && !level.isClientSide && this.handlerDirty) {
                this.refreshCapability();
            }
        }
    }

    @WrapMethod(method = "refreshCapability()Lnet/neoforged/neoforge/items/IItemHandler;", remap = false)
    private IItemHandler prts$refreshIfDelegatesChanged(Operation<IItemHandler> original) {
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return original.call();
        }
        int[] depth = PRTS_REFRESH_DEPTH.get();
        boolean acquired;
        if (depth[0] > 0) {
            acquired = this.prts$capLock.tryLock();
            if (!acquired) {
                this.handlerDirty = true;
                return this.itemCapability;
            }
        } else {
            this.prts$capLock.lock();
            acquired = true;
        }
        depth[0]++;
        try {
            if (this.prts$refreshing) {
                return this.itemCapability;
            }
            IItemHandler currentNeg = this.getNegativeHandler();
            IItemHandler currentPos = this.getPositiveHandler();
            if (!this.handlerDirty && this.itemCapability != null && this.prts$hasWrappedDelegates
                && currentNeg == this.prts$wrappedNegative && currentPos == this.prts$wrappedPositive) {
                return this.itemCapability;
            }
            this.handlerDirty = true;
            this.prts$refreshing = true;
            try {
                IItemHandler result = original.call();
                this.prts$wrappedNegative = currentNeg;
                this.prts$wrappedPositive = currentPos;
                this.prts$hasWrappedDelegates = true;
                return result;
            } finally {
                this.prts$refreshing = false;
            }
        } finally {
            depth[0]--;
            if (acquired) {
                this.prts$capLock.unlock();
            }
        }
    }

    @Override
    public void prts$onObservedInventoryRefreshed() {
        if (this.prts$updateConnectedDepth > 0) {
            return;
        }
        BlockEntity self = (BlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        IItemHandler currentNeg = this.getNegativeHandler();
        IItemHandler currentPos = this.getPositiveHandler();
        if (this.handlerDirty || !this.prts$hasWrappedDelegates
            || currentNeg != this.prts$wrappedNegative || currentPos != this.prts$wrappedPositive) {
            this.refreshCapability();
        }
    }
}
