/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency.LockCallbackDeferral;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.ReentrantLock;

/** Guards ChainConveyorBlockEntity mutable package lists and connection tables with a per-instance
 * lock and lock-free inbound transfer queues so linked conveyors never CME or ABBA-deadlock across
 * parallel topology islands without overwriting tick(). */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity", remap = false)
public abstract class PrtsCreateChainConveyorConcurrentMixin {

    @Shadow(remap = false)
    public Set<BlockPos> connections;

    @Shadow(remap = false)
    public Map<BlockPos, Object> loopPorts;

    @Shadow(remap = false)
    public Map<BlockPos, Object> travelPorts;

    @Shadow(remap = false)
    private List<Object> loopingPackages;

    @Shadow(remap = false)
    private Map<BlockPos, List<Object>> travellingPackages;

    @Shadow(remap = false)
    public boolean checkInvalid;

    @Shadow(remap = false)
    public abstract void notifyUpdate();

    @Unique
    private final ReentrantLock prts$pkgLock = new ReentrantLock();
    @Unique
    private final ConcurrentLinkedQueue<Object> prts$pendingLooping = new ConcurrentLinkedQueue<>();
    @Unique
    private final ConcurrentLinkedQueue<Map.Entry<BlockPos, Object>> prts$pendingTravelling =
        new ConcurrentLinkedQueue<>();

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentConnectionMaps(CallbackInfo ci) {
        if (this.connections != null && !(this.connections instanceof ConcurrentHashMap.KeySetView)) {
            Set<BlockPos> next = ConcurrentHashMap.newKeySet();
            next.addAll(this.connections);
            this.connections = next;
        }
        if (this.loopPorts != null && !(this.loopPorts instanceof ConcurrentHashMap)) {
            this.loopPorts = new ConcurrentHashMap<>(this.loopPorts);
        }
        if (this.travelPorts != null && !(this.travelPorts instanceof ConcurrentHashMap)) {
            this.travelPorts = new ConcurrentHashMap<>(this.travelPorts);
        }
    }

    @Unique
    private void prts$drainPendingLocked() {
        boolean changed = false;
        Object loopBox;
        while ((loopBox = this.prts$pendingLooping.poll()) != null) {
            this.loopingPackages.add(loopBox);
            changed = true;
        }
        Map.Entry<BlockPos, Object> travelEntry;
        while ((travelEntry = this.prts$pendingTravelling.poll()) != null) {
            BlockPos conn = travelEntry.getKey();
            if (this.connections.contains(conn)) {
                this.travellingPackages.computeIfAbsent(conn, k -> new ArrayList<>()).add(travelEntry.getValue());
                changed = true;
            }
        }
        if (changed) {
            this.notifyUpdate();
        }
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$guardedTick(Operation<Void> original) {
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            prts$drainPendingLocked();
            original.call();
            prts$drainPendingLocked();
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(
        method = "addLoopingPackage(Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorPackage;)Z",
        remap = false
    )
    private boolean prts$guardedAddLooping(@Coerce Object box, Operation<Boolean> original) {
        if (this.prts$pkgLock.tryLock()) {
            LockCallbackDeferral.enter();
            try {
                prts$drainPendingLocked();
                return original.call(box);
            } finally {
                this.prts$pkgLock.unlock();
                LockCallbackDeferral.exitAndDrain();
            }
        }
        // Contended cross-conveyor transfer: queue lock-free to prevent A<->B ABBA deadlock.
        this.prts$pendingLooping.add(box);
        return true;
    }

    @WrapMethod(
        method = "addTravellingPackage(Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorPackage;Lnet/minecraft/core/BlockPos;)Z",
        remap = false
    )
    private boolean prts$guardedAddTravelling(@Coerce Object box, BlockPos connection, Operation<Boolean> original) {
        if (this.prts$pkgLock.tryLock()) {
            LockCallbackDeferral.enter();
            try {
                prts$drainPendingLocked();
                return original.call(box, connection);
            } finally {
                this.prts$pkgLock.unlock();
                LockCallbackDeferral.exitAndDrain();
            }
        }
        if (!this.connections.contains(connection)) {
            return false;
        }
        this.prts$pendingTravelling.add(new AbstractMap.SimpleImmutableEntry<>(connection, box));
        return true;
    }

    @WrapMethod(method = "canAcceptMorePackages()Z", remap = false)
    private boolean prts$guardedCanAccept(Operation<Boolean> original) {
        if (!this.prts$pkgLock.tryLock()) {
            return false;
        }
        try {
            return original.call();
        } finally {
            this.prts$pkgLock.unlock();
        }
    }

    @WrapMethod(method = "canAcceptMorePackagesFromOtherConveyor()Z", remap = false)
    private boolean prts$guardedCanAcceptOther(Operation<Boolean> original) {
        if (!this.prts$pkgLock.tryLock()) {
            return false;
        }
        try {
            return original.call();
        } finally {
            this.prts$pkgLock.unlock();
        }
    }

    @WrapMethod(method = "updateBoxWorldPositions()V", remap = false)
    private void prts$guardedUpdateBoxPositions(Operation<Void> original) {
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call();
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "removeInvalidConnections()V", remap = false)
    private void prts$guardedRemoveInvalid(Operation<Void> original) {
        if (ModWaveScope.active()) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!((BlockEntity) (Object) this).isRemoved()) {
                    prts$runRemoveInvalidOnHost(original);
                }
            });
            return;
        }
        prts$runRemoveInvalidOnHost(original);
    }

    @Unique
    private void prts$runRemoveInvalidOnHost(Operation<Void> original) {
        if (KernelSettings.entityOrChunkParallelFast() || KernelSettings.modParallelFast()) {
            BlockEntity self = (BlockEntity) (Object) this;
            Level lvl = self.getLevel();
            if (lvl instanceof ServerLevel sl && !this.connections.isEmpty()) {
                BlockPos origin = self.getBlockPos();
                for (BlockPos rel : this.connections) {
                    BlockPos target = origin.offset(rel);
                    if (sl.isLoaded(target)
                            && sl.getChunkSource().getChunkNow(target.getX() >> 4, target.getZ() >> 4) == null) {
                        this.checkInvalid = true;
                        return;
                    }
                }
            }
        }
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            original.call();
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "addConnectionTo(Lnet/minecraft/core/BlockPos;)Z", remap = false)
    private boolean prts$guardedAddConnection(BlockPos target, Operation<Boolean> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$pkgLock.isHeldByCurrentThread()) {
            if (!this.prts$pkgLock.tryLock()) {
                return LockCallbackDeferral.defer(() -> {
                    this.prts$pkgLock.lock();
                    LockCallbackDeferral.enter();
                    try {
                        original.call(target);
                    } finally {
                        this.prts$pkgLock.unlock();
                        LockCallbackDeferral.exitAndDrain();
                    }
                });
            }
        } else {
            this.prts$pkgLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            return original.call(target);
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "removeConnectionTo(Lnet/minecraft/core/BlockPos;)Z", remap = false)
    private boolean prts$guardedRemoveConnection(BlockPos target, Operation<Boolean> original) {
        if (LockCallbackDeferral.hasOuterLock() && !this.prts$pkgLock.isHeldByCurrentThread()) {
            if (!this.prts$pkgLock.tryLock()) {
                return LockCallbackDeferral.defer(() -> {
                    this.prts$pkgLock.lock();
                    LockCallbackDeferral.enter();
                    try {
                        original.call(target);
                    } finally {
                        this.prts$pkgLock.unlock();
                        LockCallbackDeferral.exitAndDrain();
                    }
                });
            }
        } else {
            this.prts$pkgLock.lock();
        }
        LockCallbackDeferral.enter();
        try {
            return original.call(target);
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "write(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", remap = false)
    private void prts$guardedWrite(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, Operation<Void> original) {
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            prts$drainPendingLocked();
            original.call(compound, registries, clientPacket);
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V", remap = false)
    private void prts$guardedRead(
        CompoundTag compound, HolderLookup.Provider registries, boolean clientPacket, Operation<Void> original) {
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            this.prts$pendingLooping.clear();
            this.prts$pendingTravelling.clear();
            original.call(compound, registries, clientPacket);
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }

    @WrapMethod(method = "destroy()V", remap = false)
    private void prts$guardedDestroy(Operation<Void> original) {
        this.prts$pkgLock.lock();
        LockCallbackDeferral.enter();
        try {
            prts$drainPendingLocked();
            original.call();
        } finally {
            this.prts$pkgLock.unlock();
            LockCallbackDeferral.exitAndDrain();
        }
    }
}
