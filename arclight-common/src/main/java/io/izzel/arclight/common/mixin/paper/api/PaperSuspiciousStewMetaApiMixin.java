/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.SuspiciousStewMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.SuspiciousStewMeta.class, remap = false)
public interface PaperSuspiciousStewMetaApiMixin {

    public default boolean addCustomEffect(io.papermc.paper.potion.SuspiciousEffectEntry arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
