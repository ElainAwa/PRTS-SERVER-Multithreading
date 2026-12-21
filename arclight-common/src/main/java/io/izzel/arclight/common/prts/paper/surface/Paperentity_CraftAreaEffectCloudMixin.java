/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperAreaEffectClouds;
import org.bukkit.craftbukkit.v.entity.CraftAreaEffectCloud;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftAreaEffectCloud.class, remap = false)
public abstract class Paperentity_CraftAreaEffectCloudMixin {

    private CraftAreaEffectCloud self() {
        return (CraftAreaEffectCloud) (Object) this;
    }

    public java.util.UUID getOwnerUniqueId() {
        return PaperAreaEffectClouds.getOwnerUniqueId(this.self());
    }

    public void setOwnerUniqueId(java.util.UUID arg0) {
        PaperAreaEffectClouds.setOwnerUniqueId(this.self(), arg0);
    }
}
