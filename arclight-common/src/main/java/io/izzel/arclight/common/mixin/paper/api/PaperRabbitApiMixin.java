/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Rabbit.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Rabbit.class, remap = false)
public interface PaperRabbitApiMixin {

    public default void setMoreCarrotTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getMoreCarrotTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
