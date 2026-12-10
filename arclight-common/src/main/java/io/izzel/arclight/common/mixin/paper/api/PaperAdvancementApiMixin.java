/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.advancement.Advancement.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.advancement.Advancement.class, remap = false)
public interface PaperAdvancementApiMixin {

    public default io.papermc.paper.advancement.AdvancementDisplay getDisplay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.advancement.Advancement getParent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.advancement.Advancement> getChildren() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.advancement.Advancement getRoot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
