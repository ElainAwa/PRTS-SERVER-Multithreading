/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.FishingHookBridge;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.projectile.FishingHook;
import org.bukkit.craftbukkit.v.entity.CraftFishHook;

public final class PaperFishHooks {

    private PaperFishHooks() {
    }

    public static int getWaitTime(CraftFishHook hook) {
        return ((FishingHookBridge) hook.getHandle()).bridge$getTimeUntilLured();
    }

    public static void setWaitTime(CraftFishHook hook, int ticks) {
        ((FishingHookBridge) hook.getHandle()).bridge$setTimeUntilLured(ticks);
    }

    public static int getTimeUntilBite(CraftFishHook hook) {
        return ((FishingHookBridge) hook.getHandle()).bridge$getTimeUntilHooked();
    }

    public static void setTimeUntilBite(CraftFishHook hook, int ticks) {
        Preconditions.checkArgument(ticks >= 1, "Cannot set time until bite to less than 1 (%s<1)", ticks);
        FishingHookBridge bridge = (FishingHookBridge) hook.getHandle();
        boolean alreadyInLuringPhase = bridge.bridge$getTimeUntilHooked() > 0 && bridge.bridge$getTimeUntilLured() <= 0;
        if (!alreadyInLuringPhase) {
            FishingHook handle = hook.getHandle();
            bridge.bridge$setFishAngle(Mth.nextFloat(handle.getRandom(), bridge.bridge$getMinLureAngle(),
                bridge.bridge$getMaxLureAngle()));
            bridge.bridge$setTimeUntilLured(0);
        }
        bridge.bridge$setTimeUntilHooked(ticks);
    }

    public static void resetFishingState(CraftFishHook hook) {
        FishingHookBridge bridge = (FishingHookBridge) hook.getHandle();
        bridge.bridge$resetTimeUntilLured();
        bridge.bridge$setTimeUntilHooked(0);
    }
}
