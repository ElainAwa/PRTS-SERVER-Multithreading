/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAbstractVillager.class, remap = false)
public abstract class Paperentity_CraftAbstractVillagerMixin {

    public void resetOffers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
