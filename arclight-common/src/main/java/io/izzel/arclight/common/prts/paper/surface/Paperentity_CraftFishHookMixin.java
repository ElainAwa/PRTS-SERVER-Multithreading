/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperFishHooks;
import org.bukkit.craftbukkit.v.entity.CraftFishHook;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFishHook.class, remap = false)
public abstract class Paperentity_CraftFishHookMixin {

    private CraftFishHook self() {
        return (CraftFishHook) (Object) this;
    }

    public int getTimeUntilBite() {
        return PaperFishHooks.getTimeUntilBite(this.self());
    }

    public int getWaitTime() {
        return PaperFishHooks.getWaitTime(this.self());
    }

    public void resetFishingState() {
        PaperFishHooks.resetFishingState(this.self());
    }

    public void setTimeUntilBite(int arg0) {
        PaperFishHooks.setTimeUntilBite(this.self(), arg0);
    }

    public void setWaitTime(int arg0) {
        PaperFishHooks.setWaitTime(this.self(), arg0);
    }
}
