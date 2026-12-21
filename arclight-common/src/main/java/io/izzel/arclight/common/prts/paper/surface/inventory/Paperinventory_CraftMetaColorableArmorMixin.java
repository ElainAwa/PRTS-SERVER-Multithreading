/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaColorableArmor.class, remap = false)
public abstract class Paperinventory_CraftMetaColorableArmorMixin {

    @Shadow
    boolean hasColor() {
        throw new AssertionError();
    }

    public boolean isDyed() {
        return this.hasColor();
    }
}
