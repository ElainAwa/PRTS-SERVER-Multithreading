/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.ShulkerBullet.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.ShulkerBullet.class, remap = false)
public interface PaperShulkerBulletApiMixin {

    public default org.bukkit.util.Vector getTargetDelta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTargetDelta(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.BlockFace getCurrentMovementDirection() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCurrentMovementDirection(org.bukkit.block.BlockFace arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getFlightSteps() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setFlightSteps(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
