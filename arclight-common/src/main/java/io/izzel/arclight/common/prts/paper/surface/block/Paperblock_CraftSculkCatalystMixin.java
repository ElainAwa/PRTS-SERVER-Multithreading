/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftSculkCatalyst;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSculkCatalyst.class, remap = false)
public abstract class Paperblock_CraftSculkCatalystMixin {

    private CraftSculkCatalyst self() {
        return (CraftSculkCatalyst) (Object) this;
    }

    public void bloom(io.papermc.paper.math.Position arg0, int arg1) {
        PaperNamedBlocks.bloom(this.self(), arg0, arg1);
    }
}
