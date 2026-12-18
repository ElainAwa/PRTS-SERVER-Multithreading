/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVillagerZombie.class, remap = false)
public abstract class Paperentity_CraftVillagerZombieMixin {

    public void setConversionTime(int arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
