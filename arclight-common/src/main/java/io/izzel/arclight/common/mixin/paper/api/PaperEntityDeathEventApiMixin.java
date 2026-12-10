/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityDeathEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityDeathEvent.class, remap = false)
public abstract class PaperEntityDeathEventApiMixin {

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getReviveHealth() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setReviveHealth(double arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldPlayDeathSound() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldPlayDeathSound(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Sound getDeathSound() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDeathSound(org.bukkit.Sound arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.SoundCategory getDeathSoundCategory() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDeathSoundCategory(org.bukkit.SoundCategory arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getDeathSoundVolume() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDeathSoundVolume(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getDeathSoundPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDeathSoundPitch(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
