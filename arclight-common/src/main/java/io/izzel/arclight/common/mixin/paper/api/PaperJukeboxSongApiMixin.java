/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.JukeboxSong.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.JukeboxSong.class, remap = false)
public interface PaperJukeboxSongApiMixin {

    public default java.lang.String getTranslationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
