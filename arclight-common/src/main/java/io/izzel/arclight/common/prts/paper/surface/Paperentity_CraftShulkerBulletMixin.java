/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftShulkerBullet.class, remap = false)
public abstract class Paperentity_CraftShulkerBulletMixin {

    public org.bukkit.block.BlockFace getCurrentMovementDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getFlightSteps() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.Vector getTargetDelta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCurrentMovementDirection(org.bukkit.block.BlockFace arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFlightSteps(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTargetDelta(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
