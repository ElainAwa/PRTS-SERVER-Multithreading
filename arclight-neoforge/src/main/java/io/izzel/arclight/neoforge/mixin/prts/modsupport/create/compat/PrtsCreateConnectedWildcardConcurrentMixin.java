/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Synchronizes Create Connected LinkWildcardNetworkHandler static tables so wildcard redstone
 * link transmitters and receivers cannot race under parallel redstone-link execution. */
@LoadIfMod(modid = "create_connected", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.hlysine.create_connected.content.redstonelinkwildcard.LinkWildcardNetworkHandler",
    remap = false
)
public abstract class PrtsCreateConnectedWildcardConcurrentMixin {

    @Unique
    private static final Object PRTS_WILDCARD_LOCK = new Object();

    @Mutable
    @Final
    @Shadow(remap = false)
    static Map<LevelAccessor, Map<Object, Set<Object>>> transmitter_connections;

    @Mutable
    @Final
    @Shadow(remap = false)
    static Map<LevelAccessor, Map<Object, Set<Object>>> receiver_connections;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentWildcardMaps(CallbackInfo ci) {
        if (!(transmitter_connections instanceof ConcurrentHashMap)) {
            transmitter_connections = transmitter_connections == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(transmitter_connections);
        }
        if (!(receiver_connections instanceof ConcurrentHashMap)) {
            receiver_connections = receiver_connections == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(receiver_connections);
        }
    }

    @WrapMethod(method = "onLoadWorld(Lnet/neoforged/neoforge/event/level/LevelEvent$Load;)V", remap = false)
    private static void prts$syncOnLoadWorld(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_WILDCARD_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(method = "onUnloadWorld(Lnet/neoforged/neoforge/event/level/LevelEvent$Unload;)V", remap = false)
    private static void prts$syncOnUnloadWorld(@Coerce Object event, Operation<Void> original) {
        synchronized (PRTS_WILDCARD_LOCK) {
            original.call(event);
        }
    }

    @WrapMethod(
        method = "updateNetworkOf(Lcom/simibubi/create/content/redstone/link/RedstoneLinkNetworkHandler;Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)Z",
        remap = false
    )
    private static boolean prts$syncUpdateNetworkOf(
        @Coerce Object handler, LevelAccessor world, @Coerce Object actor, Operation<Boolean> original) {
        synchronized (PRTS_WILDCARD_LOCK) {
            return original.call(handler, world, actor);
        }
    }

    @WrapMethod(
        method = "addToNetwork(Lcom/simibubi/create/content/redstone/link/RedstoneLinkNetworkHandler;Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V",
        remap = false
    )
    private static void prts$syncAddToNetwork(
        @Coerce Object handler, LevelAccessor world, @Coerce Object actor, Operation<Void> original) {
        synchronized (PRTS_WILDCARD_LOCK) {
            original.call(handler, world, actor);
        }
    }

    @WrapMethod(
        method = "removeFromNetwork(Lcom/simibubi/create/content/redstone/link/RedstoneLinkNetworkHandler;Lnet/minecraft/world/level/LevelAccessor;Lcom/simibubi/create/content/redstone/link/IRedstoneLinkable;)V",
        remap = false
    )
    private static void prts$syncRemoveFromNetwork(
        @Coerce Object handler, LevelAccessor world, @Coerce Object actor, Operation<Void> original) {
        synchronized (PRTS_WILDCARD_LOCK) {
            original.call(handler, world, actor);
        }
    }
}
