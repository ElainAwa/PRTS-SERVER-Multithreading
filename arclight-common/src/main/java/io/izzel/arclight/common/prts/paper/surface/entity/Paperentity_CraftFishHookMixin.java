/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftFishHook;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFishHook.class, remap = false)
public abstract class Paperentity_CraftFishHookMixin {

    private CraftFishHook self() {
        return (CraftFishHook) (Object) this;
    }

    public int getTimeUntilBite() {
        return PaperEntityMiscHelpers.FishHooks.getTimeUntilBite(this.self());
    }

    public int getWaitTime() {
        return PaperEntityMiscHelpers.FishHooks.getWaitTime(this.self());
    }

    public void resetFishingState() {
        PaperEntityMiscHelpers.FishHooks.resetFishingState(this.self());
    }

    public void setTimeUntilBite(int arg0) {
        PaperEntityMiscHelpers.FishHooks.setTimeUntilBite(this.self(), arg0);
    }

    public void setWaitTime(int arg0) {
        PaperEntityMiscHelpers.FishHooks.setWaitTime(this.self(), arg0);
    }
}
