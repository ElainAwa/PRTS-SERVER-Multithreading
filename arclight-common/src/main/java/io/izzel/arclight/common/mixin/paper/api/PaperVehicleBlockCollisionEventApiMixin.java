/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.vehicle.VehicleBlockCollisionEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.vehicle.VehicleBlockCollisionEvent.class, remap = false)
public abstract class PaperVehicleBlockCollisionEventApiMixin {

    public org.bukkit.util.Vector getVelocity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
