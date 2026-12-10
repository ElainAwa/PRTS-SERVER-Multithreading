/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.command.FormattedCommandAlias.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.command.FormattedCommandAlias.class, remap = false)
public abstract class PaperFormattedCommandAliasApiMixin {

    public java.lang.String getTimingName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
