/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftBeehive;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBeehive.class, remap = false)
public abstract class Paperblock_CraftBeehiveMixin {

    private CraftBeehive self() {
        return (CraftBeehive) (Object) this;
    }

    public void clearEntities() {
        PaperNamedBlocks.clearBees(this.self());
    }
}
