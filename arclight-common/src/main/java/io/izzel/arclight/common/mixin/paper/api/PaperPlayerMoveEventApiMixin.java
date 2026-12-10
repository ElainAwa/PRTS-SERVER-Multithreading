/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerMoveEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerMoveEvent.class, remap = false)
public abstract class PaperPlayerMoveEventApiMixin {

    public boolean hasChangedPosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasExplicitlyChangedPosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChangedBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasExplicitlyChangedBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChangedOrientation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
