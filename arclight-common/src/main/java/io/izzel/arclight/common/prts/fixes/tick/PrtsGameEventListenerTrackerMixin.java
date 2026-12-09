/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.EuclideanGameEventListenerRegistry;
import net.minecraft.world.level.gameevent.GameEventListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks live GameEventListener registrations per ServerLevel for O(1) empty-world skips. */
@Mixin(EuclideanGameEventListenerRegistry.class)
public abstract class PrtsGameEventListenerTrackerMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "register(Lnet/minecraft/world/level/gameevent/GameEventListener;)V",
        at = @At("HEAD"))
    private void prts$onRegisterListener(GameEventListener listener, CallbackInfo ci) {
        GameEventFastTrack.noteRegistered(this.level, listener);
    }

    @Inject(method = "unregister(Lnet/minecraft/world/level/gameevent/GameEventListener;)V",
        at = @At("HEAD"))
    private void prts$onUnregisterListener(GameEventListener listener, CallbackInfo ci) {
        GameEventFastTrack.noteUnregistered(this.level, listener);
    }
}
