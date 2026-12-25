/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicLong;

/** Protects ChainConveyorRoutingTable mutations with deterministic monotonic lock ordering on
 * advertiseTo() so linked chain conveyors cannot CME or deadlock during route propagation. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorRoutingTable", remap = false)
public abstract class PrtsCreateChainRoutingTableConcurrentMixin
    implements PrtsModConcurrency.OrderedLockIdBridge {

    @Unique
    private static final AtomicLong PRTS_TABLE_ID_GEN = new AtomicLong(1L);

    @Unique
    private final long prts$tableId = PRTS_TABLE_ID_GEN.getAndIncrement();

    @Override
    public long prts$orderedLockId() {
        return this.prts$tableId;
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$syncTick(Operation<Void> original) {
        synchronized (this) {
            original.call();
        }
    }

    @WrapMethod(method = "shouldAdvertise()Z", remap = false)
    private boolean prts$syncShouldAdvertise(Operation<Boolean> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @WrapMethod(method = "receivePortInfo(Ljava/lang/String;Lnet/minecraft/core/BlockPos;)V", remap = false)
    private void prts$syncReceivePortInfo(String filter, BlockPos connection, Operation<Void> original) {
        synchronized (this) {
            original.call(filter, connection);
        }
    }

    @WrapMethod(method = "getExitFor(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/core/BlockPos;", remap = false)
    private BlockPos prts$syncGetExitFor(ItemStack box, Operation<BlockPos> original) {
        synchronized (this) {
            return original.call(box);
        }
    }

    @WrapMethod(method = "createSummary()Ljava/util/Collection;", remap = false)
    private Collection<? extends Component> prts$syncCreateSummary(
        Operation<Collection<? extends Component>> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @WrapMethod(
        method = "advertiseTo(Lnet/minecraft/core/BlockPos;Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorRoutingTable;)V",
        remap = false
    )
    private void prts$orderedAdvertiseTo(BlockPos connection, @Coerce Object otherTable, Operation<Void> original) {
        if (otherTable == null || otherTable == this) {
            synchronized (this) {
                original.call(connection, otherTable);
            }
            return;
        }
        long otherId = otherTable instanceof PrtsModConcurrency.OrderedLockIdBridge other
            ? other.prts$orderedLockId() : System.identityHashCode(otherTable);
        Object first = this.prts$tableId <= otherId ? this : otherTable;
        Object second = this.prts$tableId <= otherId ? otherTable : this;
        synchronized (first) {
            synchronized (second) {
                original.call(connection, otherTable);
            }
        }
    }
}
