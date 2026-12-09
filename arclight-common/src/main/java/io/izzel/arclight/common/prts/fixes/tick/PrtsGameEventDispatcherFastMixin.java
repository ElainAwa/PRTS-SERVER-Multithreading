/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.GameEventDispatcher;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Short-circuits GameEventDispatcher.post when a world has zero registered GameEventListeners
 * and zero Bukkit GenericGameEvent handlers, avoiding 3x3 chunk lookups and registry allocations. */
@Mixin(GameEventDispatcher.class)
public abstract class PrtsGameEventDispatcherFastMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "post", at = @At("HEAD"), cancellable = true)
    private void prts$skipEmptyGameEventWorld(Holder<GameEvent> holder, Vec3 pos,
                                              GameEvent.Context context, CallbackInfo ci) {
        if (KernelSettings.entityOrChunkParallelFast() && holder != null
            && GameEventFastTrack.canSkipGameEvent(this.level, pos, holder.value().notificationRadius())) {
            ci.cancel();
        }
    }
}
