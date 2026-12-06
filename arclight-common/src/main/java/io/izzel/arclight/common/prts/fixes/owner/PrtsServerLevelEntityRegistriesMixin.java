/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces ServerLevel.navigatingMobs with a concurrent set after construction for thread-safe worker tracking callbacks. */
@Mixin(ServerLevel.class)
public abstract class PrtsServerLevelEntityRegistriesMixin {

    @Shadow
    @Final
    @Mutable
    Set<Mob> navigatingMobs;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentNavigatingMobs(CallbackInfo ci) {
        Set<Mob> concurrent = ConcurrentHashMap.newKeySet();
        if (this.navigatingMobs != null && !this.navigatingMobs.isEmpty()) {
            concurrent.addAll(this.navigatingMobs);
        }
        this.navigatingMobs = concurrent;
    }
}
