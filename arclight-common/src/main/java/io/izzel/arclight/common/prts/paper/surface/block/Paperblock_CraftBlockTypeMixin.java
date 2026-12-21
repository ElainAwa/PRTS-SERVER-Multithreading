/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import org.bukkit.craftbukkit.v.block.CraftBlockType;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlockType.class, remap = false)
public abstract class Paperblock_CraftBlockTypeMixin {

    private CraftBlockType<?> self() {
        return (CraftBlockType<?>) (Object) this;
    }

    public boolean hasCollision() {
        return PaperBlockHelpers.BlockStates.hasCollision(this.self());
    }
}
