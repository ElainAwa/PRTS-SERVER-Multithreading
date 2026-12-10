/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.potion.PotionEffect.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.potion.PotionEffect.class, remap = false)
public abstract class PaperPotionEffectApiMixin {

    public org.bukkit.potion.PotionEffect withType(org.bukkit.potion.PotionEffectType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect withDuration(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect withAmplifier(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect withAmbient(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect withParticles(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect withIcon(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffect getHiddenPotionEffect() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
