/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;
import java.util.Arrays;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlockType.class, remap = false)
public abstract class Paperblock_CraftBlockTypeMixin {

    private CraftBlockType<?> self() {
        return (CraftBlockType<?>) (Object) this;
    }

    public boolean hasCollision() {
        return PaperBlockHelpers.BlockStates.hasCollision(this.self());
    }

    /** Behaviour: returns true as soon as any declared method matches params instead of failing when
     * modded blocks declare additional overloads/helpers with the same parameter signature. Why here:
     * CraftBlockType.<init> calls isInteractable -> hasMethod for every block Material. */
    @Inject(method = "hasMethod", at = @At("HEAD"), cancellable = true, remap = false)
    private static void prts$tolerateModdedOverloads(Class<?> clazz, Class<?>[] params,
                                                     CallbackInfoReturnable<Boolean> cir) {
        for (Method method : clazz.getDeclaredMethods()) {
            if (Arrays.equals(method.getParameterTypes(), params)) {
                cir.setReturnValue(Boolean.TRUE);
                return;
            }
        }
        cir.setReturnValue(Boolean.FALSE);
    }
}
