/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.ServerLinks.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.ServerLinks.class, remap = false)
public interface PaperServerLinksApiMixin {

    public default org.bukkit.ServerLinks.ServerLink addLink(
            net.kyori.adventure.text.Component arg0, java.net.URI arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
