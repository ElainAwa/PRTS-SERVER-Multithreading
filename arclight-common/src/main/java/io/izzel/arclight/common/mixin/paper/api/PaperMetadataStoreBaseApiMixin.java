/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.metadata.MetadataStoreBase.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.metadata.MetadataStoreBase.class, remap = false)
public abstract class PaperMetadataStoreBaseApiMixin<T> {

    public void removeAll(org.bukkit.plugin.Plugin arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
