/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes block/fluid scheduled ticks triggered inside an owner worker body (for example stepping
 * on pressure plates or disturbing fluids) to the parked server thread so LevelTicks priority
 * queues remain single-writer. */
@Mixin(LevelTicks.class)
public abstract class PrtsOwnerLevelTicksMixin<T> {

    @Inject(method = "schedule(Lnet/minecraft/world/ticks/ScheduledTick;)V",
        at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void prts$gateWorkerScheduleTick(ScheduledTick<T> tick, CallbackInfo ci) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        LevelTicks<T> self = (LevelTicks<T>) (Object) this;
        OwnerWorkerSideEffects.runOnHost(() -> {
            self.schedule(tick);
            return null;
        });
        ci.cancel();
    }
}
