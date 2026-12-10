/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Sound.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Sound.class, remap = false)
public abstract class PaperSoundApiMixin {

    public net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
