/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.vehicle.VehicleCollisionEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.vehicle.VehicleCollisionEvent.class, remap = false)
public abstract class PaperVehicleCollisionEventApiMixin {

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
