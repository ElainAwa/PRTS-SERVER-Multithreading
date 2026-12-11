/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerRespawnEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerRespawnEvent.class, remap = false)
public abstract class PaperPlayerRespawnEventApiMixin {

    public java.util.Set<org.bukkit.event.player.PlayerRespawnEvent.RespawnFlag> getRespawnFlags() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
