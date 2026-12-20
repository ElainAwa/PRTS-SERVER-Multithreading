/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftMinecartHopper.class, remap = false)
public abstract class Paperentity_CraftMinecartHopperMixin {

    public int getPickupCooldown() {
        throw new UnsupportedOperationException("Hopper minecarts don't have cooldowns");
    }

    public void setPickupCooldown(int arg0) {
        throw new UnsupportedOperationException("Hopper minecarts don't have cooldowns");
    }
}
