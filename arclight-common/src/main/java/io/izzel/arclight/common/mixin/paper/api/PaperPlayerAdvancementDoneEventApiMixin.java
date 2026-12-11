/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerAdvancementDoneEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerAdvancementDoneEvent.class, remap = false)
public abstract class PaperPlayerAdvancementDoneEventApiMixin {

    public net.kyori.adventure.text.Component message() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void message(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
