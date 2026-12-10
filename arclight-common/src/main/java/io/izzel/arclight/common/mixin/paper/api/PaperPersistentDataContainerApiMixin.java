/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.persistence.PersistentDataContainer.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.persistence.PersistentDataContainer.class, remap = false)
public interface PaperPersistentDataContainerApiMixin {

    public default void readFromBytes(byte[] arg0, boolean arg1) throws java.io.IOException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void readFromBytes(byte[] arg0) throws java.io.IOException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
