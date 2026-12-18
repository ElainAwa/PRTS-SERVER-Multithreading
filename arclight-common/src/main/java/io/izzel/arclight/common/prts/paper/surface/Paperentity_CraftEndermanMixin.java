/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderman.class, remap = false)
public abstract class Paperentity_CraftEndermanMixin {

    public boolean hasBeenStaredAt() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isScreaming() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasBeenStaredAt(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setScreaming(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean teleportRandomly() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
