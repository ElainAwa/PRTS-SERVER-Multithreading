/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPanda.class, remap = false)
public abstract class Paperentity_CraftPandaMixin {

    public org.bukkit.entity.Panda$Gene getCombinedGene() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getEatingTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSneezeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEatingTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSneezeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setUnhappyTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
