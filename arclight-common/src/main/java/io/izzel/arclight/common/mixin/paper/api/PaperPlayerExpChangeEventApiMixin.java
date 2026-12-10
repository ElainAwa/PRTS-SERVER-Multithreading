/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerExpChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerExpChangeEvent.class, remap = false)
public abstract class PaperPlayerExpChangeEventApiMixin {

    public org.bukkit.entity.Entity getSource() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
