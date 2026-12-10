/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.SoundCategory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.SoundCategory.class, remap = false)
public abstract class PaperSoundCategoryApiMixin {

    public net.kyori.adventure.sound.Sound.Source soundSource() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
