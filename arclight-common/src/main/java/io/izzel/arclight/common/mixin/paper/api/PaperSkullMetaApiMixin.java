/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.SkullMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.SkullMeta.class, remap = false)
public interface PaperSkullMetaApiMixin {

    public default void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
