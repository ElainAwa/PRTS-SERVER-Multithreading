/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftTameableAnimal;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTameableAnimal.class, remap = false)
public abstract class Paperentity_CraftTameableAnimalMixin {

    private CraftTameableAnimal self() {
        return (CraftTameableAnimal) (Object) this;
    }

    public java.util.UUID getOwnerUniqueId() {
        return PaperMobHelpers.TameableAnimals.getOwnerUniqueId(this.self());
    }
}
