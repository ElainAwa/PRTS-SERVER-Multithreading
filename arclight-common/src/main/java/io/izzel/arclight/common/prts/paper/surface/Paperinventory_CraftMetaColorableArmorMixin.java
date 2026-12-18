/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaColorableArmor.class, remap = false)
public abstract class Paperinventory_CraftMetaColorableArmorMixin {

    public boolean isDyed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
