/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperSkullProfiles;
import org.bukkit.craftbukkit.v.block.CraftSkull;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSkull.class, remap = false)
public abstract class Paperblock_CraftSkullMixin {

    private CraftSkull self() {
        return (CraftSkull) (Object) this;
    }

    public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        return PaperSkullProfiles.get(this.self());
    }

    public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        PaperSkullProfiles.set(this.self(), arg0);
    }
}
