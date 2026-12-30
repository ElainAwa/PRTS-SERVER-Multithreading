/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;

/** Notifies Create: Connected proxy inventory block entities whenever their observed Create
 * capability behaviour refreshes or invalidates a target handler. */
@LoadIfMod(modid = "create_connected", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(
    targets = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.CapManipulationBehaviourBase",
    remap = false
)
public abstract class PrtsCreateConnectedCapRefreshMixin {

    @Unique
    private static volatile MethodHandle prts$blockEntityGetter;

    @Unique
    private static volatile boolean prts$lookupDone;

    @Inject(method = "findNewCapability()V", at = @At("RETURN"), remap = false)
    private void prts$notifyOnFindNewCapability(CallbackInfo ci) {
        this.prts$notifyOwner();
    }

    @Inject(method = "onHandlerInvalidated()Z", at = @At("RETURN"), remap = false)
    private void prts$notifyOnHandlerInvalidated(CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            this.prts$notifyOwner();
        }
    }

    @Unique
    private void prts$notifyOwner() {
        MethodHandle getter = prts$resolveOwnerGetter(this.getClass());
        if (getter == null) {
            return;
        }
        try {
            Object owner = getter.invoke(this);
            if (owner instanceof PrtsModConcurrency.ConnectedInventoryRefreshBridge bridge) {
                bridge.prts$onObservedInventoryRefreshed();
            }
        } catch (Throwable ignored) {
            // Keep vanilla capability lookup resilient if target layout changes in a future mod version.
        }
    }

    @Unique
    private static MethodHandle prts$resolveOwnerGetter(Class<?> behaviourClass) {
        if (prts$lookupDone) {
            return prts$blockEntityGetter;
        }
        synchronized (PrtsCreateConnectedCapRefreshMixin.class) {
            if (prts$lookupDone) {
                return prts$blockEntityGetter;
            }
            for (Class<?> cur = behaviourClass; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                try {
                    Field field = cur.getDeclaredField("blockEntity");
                    field.setAccessible(true);
                    prts$blockEntityGetter = MethodHandles.lookup().unreflectGetter(field);
                    break;
                } catch (NoSuchFieldException ignored) {
                    // Walk up to BlockEntityBehaviour.
                } catch (Throwable ignored) {
                    break;
                }
            }
            prts$lookupDone = true;
            return prts$blockEntityGetter;
        }
    }
}
