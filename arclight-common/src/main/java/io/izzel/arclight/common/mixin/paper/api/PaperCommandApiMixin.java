/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.command.Command.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.command.Command.class, remap = false)
public abstract class PaperCommandApiMixin {

    public java.lang.String getTimingName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component permissionMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void permissionMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canBeOverriden() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
