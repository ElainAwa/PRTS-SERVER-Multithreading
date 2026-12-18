/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTameableAnimal.class, remap = false)
public abstract class Paperentity_CraftTameableAnimalMixin {

    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
