/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.UUID;
import java.util.function.ToIntFunction;

/** Synchronizes UnloadedLinkTickCache.get() so its internal HashMap and gameTime field remain
 * thread-safe if invoked directly from concurrent worker threads. */
@LoadIfMod(modid = "stellarcreateoptimization", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "org.stellarvan.stellarcreateoptimization.logistics.UnloadedLinkTickCache", remap = false)
public abstract class PrtsStellarUnloadedLinkTickCacheMixin {

    @WrapMethod(method = "get(JLjava/util/UUID;Ljava/util/function/ToIntFunction;)I", remap = false)
    private int prts$syncGet(
        long gameTime, UUID networkId, ToIntFunction<UUID> loader, Operation<Integer> original) {
        synchronized (this) {
            return original.call(gameTime, networkId, loader);
        }
    }
}
