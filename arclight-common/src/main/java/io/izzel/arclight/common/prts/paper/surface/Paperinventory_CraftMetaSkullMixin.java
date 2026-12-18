/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaSkull.class, remap = false)
public abstract class Paperinventory_CraftMetaSkullMixin {

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
