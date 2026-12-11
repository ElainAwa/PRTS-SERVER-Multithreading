/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.LingeringPotionSplashEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.LingeringPotionSplashEvent.class, remap = false)
public abstract class PaperLingeringPotionSplashEventApiMixin {

    public void allowsEmptyCreation(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean allowsEmptyCreation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
