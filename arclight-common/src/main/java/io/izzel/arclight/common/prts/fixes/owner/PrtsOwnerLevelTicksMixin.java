/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;

/** Routes block/fluid scheduled ticks triggered inside an owner worker body (for example stepping
 * on pressure plates or disturbing fluids) to the parked server thread so LevelTicks priority
 * queues remain single-writer. */
@Mixin(LevelTicks.class)
public abstract class PrtsOwnerLevelTicksMixin<T> {

    @WrapMethod(method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V")
    @SuppressWarnings("unchecked")
    private void prts$gateWorkerScheduleTick(ScheduledTick<T> tick, Operation<Void> original) {
        if (!OwnerWorkerSideEffects.active() || !OwnerHostEventDispatch.active()) {
            original.call(tick);
            return;
        }
        LevelTicks<T> self = (LevelTicks<T>) (Object) this;
        OwnerWorkerSideEffects.runOnHost(() -> {
            self.schedule(tick);
            return null;
        });
    }
}
