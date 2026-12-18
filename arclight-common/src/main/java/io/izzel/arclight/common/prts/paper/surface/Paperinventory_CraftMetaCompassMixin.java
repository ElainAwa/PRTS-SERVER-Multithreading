/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaCompass.class, remap = false)
public abstract class Paperinventory_CraftMetaCompassMixin {

    public void clearLodestone() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isLodestoneCompass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
