/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperKeyedApis;
import org.bukkit.craftbukkit.v.CraftMusicInstrument;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.MusicInstrument.class, remap = false)
public abstract class PaperMusicInstrumentMixin {

    public org.bukkit.NamespacedKey getKey() {
        return PaperKeyedApis.musicInstrumentKey((CraftMusicInstrument) (Object) this);
    }
}
