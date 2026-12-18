/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftFox.class, remap = false)
public abstract class Paperentity_CraftFoxMixin {

    public boolean isDefending() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInterested() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isLeaping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDefending(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFaceplanted(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setInterested(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLeaping(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
