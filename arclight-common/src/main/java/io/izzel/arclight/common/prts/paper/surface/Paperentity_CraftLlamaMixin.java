/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftLlama.class, remap = false)
public abstract class Paperentity_CraftLlamaMixin {

    public org.bukkit.entity.Llama getCaravanHead() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Llama getCaravanTail() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasCaravanTail() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean inCaravan() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void joinCaravan(org.bukkit.entity.Llama arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void leaveCaravan() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
