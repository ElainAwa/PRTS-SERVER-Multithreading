/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity;

import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

@Mixin(EntitySelector.class)
public abstract class EntitySelectorMixin {

    @Shadow @Final @Mutable
    public static Predicate<Entity> NO_SPECTATORS;

    @Shadow @Final @Mutable
    public static Predicate<Entity> NO_CREATIVE_OR_SPECTATOR;

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void paper$filterAffectsSpawning(CallbackInfo ci) {
        Predicate<Entity> spectators = NO_SPECTATORS;
        Predicate<Entity> creativeOrSpectators = NO_CREATIVE_OR_SPECTATOR;
        NO_SPECTATORS = spectators.and(EntitySelectorMixin::paper$affectsSpawning);
        NO_CREATIVE_OR_SPECTATOR = creativeOrSpectators.and(EntitySelectorMixin::paper$affectsSpawning);
    }

    private static boolean paper$affectsSpawning(Entity entity) {
        return !(entity instanceof ServerPlayer player)
            || ((ServerPlayerBridge) player).bridge$getAffectsSpawning();
    }
}
