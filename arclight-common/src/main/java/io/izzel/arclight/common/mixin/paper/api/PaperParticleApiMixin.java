/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Particle.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Particle.class, remap = false)
public abstract class PaperParticleApiMixin {

    public com.destroystokyo.paper.ParticleBuilder builder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
