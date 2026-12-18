/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.advancement.CraftAdvancement.class, remap = false)
public abstract class Paperadvancement_CraftAdvancementMixin {

    public net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection getChildren() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.advancement.Advancement getParent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.advancement.Advancement getRoot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
