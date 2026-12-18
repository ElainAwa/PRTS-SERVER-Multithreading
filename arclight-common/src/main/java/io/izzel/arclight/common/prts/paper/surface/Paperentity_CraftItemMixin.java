/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftItem.class, remap = false)
public abstract class Paperentity_CraftItemMixin {

    public boolean canMobPickup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canPlayerPickup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getHealth() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanMobPickup(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanPlayerPickup(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHealth(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWillAge(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willAge() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
