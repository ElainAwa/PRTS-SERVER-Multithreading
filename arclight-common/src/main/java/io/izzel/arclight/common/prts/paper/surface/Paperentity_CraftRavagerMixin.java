/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftRavager.class, remap = false)
public abstract class Paperentity_CraftRavagerMixin {

    public int getAttackTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getRoarTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getStunnedTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAttackTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRoarTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setStunnedTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
