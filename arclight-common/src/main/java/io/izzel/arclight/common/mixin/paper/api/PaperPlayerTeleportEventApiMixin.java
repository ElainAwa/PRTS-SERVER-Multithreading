/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerTeleportEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerTeleportEvent.class, remap = false)
public abstract class PaperPlayerTeleportEventApiMixin {

    public boolean willDismountPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<io.papermc.paper.entity.TeleportFlag.Relative> getRelativeTeleportationFlags() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
