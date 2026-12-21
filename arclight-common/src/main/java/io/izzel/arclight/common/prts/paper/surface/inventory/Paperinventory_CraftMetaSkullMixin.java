/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSkullProfiles;
import org.bukkit.craftbukkit.v.inventory.CraftMetaSkull;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaSkull.class, remap = false)
public abstract class Paperinventory_CraftMetaSkullMixin {

    private CraftMetaSkull self() {
        return (CraftMetaSkull) (Object) this;
    }

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        return PaperSkullProfiles.get(this.self());
    }

    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        PaperSkullProfiles.set(this.self(), arg0);
    }
}
