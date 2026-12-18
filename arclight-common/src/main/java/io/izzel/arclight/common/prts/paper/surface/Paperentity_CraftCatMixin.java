/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftCat.class, remap = false)
public abstract class Paperentity_CraftCatMixin {

    public boolean isHeadUp() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isLyingDown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHeadUp(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLyingDown(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
