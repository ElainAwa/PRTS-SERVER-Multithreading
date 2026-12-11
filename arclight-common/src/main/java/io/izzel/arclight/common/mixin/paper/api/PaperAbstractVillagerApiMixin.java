/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.AbstractVillager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.AbstractVillager.class, remap = false)
public interface PaperAbstractVillagerApiMixin {

    public default void resetOffers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
