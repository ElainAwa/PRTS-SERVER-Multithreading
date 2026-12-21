/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlockEntityState.class, remap = false)
public abstract class Paperblock_CraftBlockEntityStateMixin {

    public boolean isSnapshot() {
        return true;
    }
}
