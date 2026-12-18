/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVex.class, remap = false)
public abstract class Paperentity_CraftVexMixin {

    public int getLimitedLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Mob getSummoner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasLimitedLifetime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLimitedLifetime(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLimitedLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSummoner(org.bukkit.entity.Mob arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
