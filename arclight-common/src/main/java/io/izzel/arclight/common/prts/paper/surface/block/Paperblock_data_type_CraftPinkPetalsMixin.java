/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockData;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.data.type.CraftPinkPetals.class, remap = false)
public abstract class Paperblock_data_type_CraftPinkPetalsMixin {

    private CraftBlockData self() {
        return (CraftBlockData) (Object) this;
    }

    public int getMinimumFlowerAmount() {
        return PaperBlockData.minimum(this.self(), "flower_amount");
    }
}
