/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit.event;

import io.izzel.arclight.common.mod.util.BukkitEventFastGate;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refreshes {@link BukkitEventFastGate} whenever Bukkit HandlerLists are baked or mutated. */
@Mixin(value = HandlerList.class, remap = false)
public abstract class HandlerListMixin {

    @Inject(method = "bakeAll", at = @At("RETURN"), remap = false)
    private static void arclight$refreshFastGateOnBakeAll(CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "bake", at = @At("RETURN"), remap = false)
    private void arclight$refreshFastGateOnBake(CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "register(Lorg/bukkit/plugin/RegisteredListener;)V", at = @At("RETURN"), remap = false)
    private void arclight$refreshFastGateOnRegister(RegisteredListener listener, CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "unregister(Lorg/bukkit/plugin/RegisteredListener;)V", at = @At("RETURN"), remap = false)
    private void arclight$refreshFastGateOnUnregisterListener(RegisteredListener listener, CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "unregister(Lorg/bukkit/plugin/Plugin;)V", at = @At("RETURN"), remap = false)
    private void arclight$refreshFastGateOnUnregisterPlugin(Plugin plugin, CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "unregister(Lorg/bukkit/event/Listener;)V", at = @At("RETURN"), remap = false)
    private void arclight$refreshFastGateOnUnregisterHandler(Listener listener, CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }

    @Inject(method = "unregisterAll()V", at = @At("RETURN"), remap = false)
    private static void arclight$refreshFastGateOnUnregisterAll(CallbackInfo ci) {
        BukkitEventFastGate.refreshAll();
    }
}
