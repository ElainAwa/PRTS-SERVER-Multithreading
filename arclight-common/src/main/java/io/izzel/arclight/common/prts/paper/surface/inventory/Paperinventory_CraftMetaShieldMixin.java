/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import org.bukkit.block.Banner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaShield.class, remap = false)
public abstract class Paperinventory_CraftMetaShieldMixin {

    @Shadow
    private Banner banner;

    public void clearBlockState() {
        this.banner = null;
    }
}
