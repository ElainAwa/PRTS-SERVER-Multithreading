/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.attribute.CraftAttributeMap.class, remap = false)
public abstract class Paperattribute_CraftAttributeMapMixin {

    public void registerAttribute(org.bukkit.attribute.Attribute arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
