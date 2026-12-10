/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.MushroomCow.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.MushroomCow.class, remap = false)
public interface PaperMushroomCowApiMixin {

    public default boolean addEffectToNextStew(io.papermc.paper.potion.SuspiciousEffectEntry arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getStewEffectDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setStewEffectDuration(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.potion.PotionEffectType getStewEffectType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setStewEffect(org.bukkit.potion.PotionEffectType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<io.papermc.paper.potion.SuspiciousEffectEntry> getStewEffects() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setStewEffects(java.util.List<io.papermc.paper.potion.SuspiciousEffectEntry> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
