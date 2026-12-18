/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftRabbit.class, remap = false)
public abstract class Paperentity_CraftRabbitMixin {

    public int getMoreCarrotTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setMoreCarrotTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
