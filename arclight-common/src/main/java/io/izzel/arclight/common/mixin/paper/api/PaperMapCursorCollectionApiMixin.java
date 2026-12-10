/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.map.MapCursorCollection.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.map.MapCursorCollection.class, remap = false)
public abstract class PaperMapCursorCollectionApiMixin {

    public org.bukkit.map.MapCursor addCursor(
            int arg0, int arg1, byte arg2, byte arg3, boolean arg4, net.kyori.adventure.text.Component arg5) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
