/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.generator.structure.Structure.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.generator.structure.Structure.class, remap = false)
public abstract class PaperStructureApiMixin {

    public org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
