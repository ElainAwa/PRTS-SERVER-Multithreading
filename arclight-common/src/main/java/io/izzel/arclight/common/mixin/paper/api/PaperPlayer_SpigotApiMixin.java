/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Player.Spigot.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Player.Spigot.class, remap = false)
public abstract class PaperPlayer_SpigotApiMixin {

    public int getPing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
