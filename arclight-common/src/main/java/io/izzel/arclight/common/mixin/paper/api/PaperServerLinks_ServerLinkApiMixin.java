/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.ServerLinks.ServerLink.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.ServerLinks.ServerLink.class, remap = false)
public interface PaperServerLinks_ServerLinkApiMixin {

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
