/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.MusicInstrument.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.MusicInstrument.class, remap = false)
public abstract class PaperMusicInstrumentApiMixin {

    public org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
