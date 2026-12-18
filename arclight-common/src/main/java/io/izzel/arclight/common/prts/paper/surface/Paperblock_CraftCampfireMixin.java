/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCampfire.class, remap = false)
public abstract class Paperblock_CraftCampfireMixin {

    public boolean isCookingDisabled(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void startCooking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean startCooking(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopCooking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean stopCooking(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
