/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.command.CommandMap.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.command.CommandMap.class, remap = false)
public interface PaperCommandMapApiMixin {

    public default java.util.Map<java.lang.String, org.bukkit.command.Command> getKnownCommands() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
