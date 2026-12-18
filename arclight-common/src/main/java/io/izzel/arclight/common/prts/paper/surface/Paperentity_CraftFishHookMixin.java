/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFishHook.class, remap = false)
public abstract class Paperentity_CraftFishHookMixin {

    public int getTimeUntilBite() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getWaitTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetFishingState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTimeUntilBite(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWaitTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
