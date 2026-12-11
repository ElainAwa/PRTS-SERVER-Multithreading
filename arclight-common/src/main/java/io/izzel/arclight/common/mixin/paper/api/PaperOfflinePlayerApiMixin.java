/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.OfflinePlayer.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.OfflinePlayer.class, remap = false)
public interface PaperOfflinePlayerApiMixin {

    public default boolean isConnected() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayer(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayer(java.lang.String arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayer(java.lang.String arg0, java.util.Date arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayer(java.lang.String arg0, java.util.Date arg1, java.lang.String arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.BanEntry banPlayer(
            java.lang.String arg0, java.util.Date arg1, java.lang.String arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default long getLastLogin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default long getLastSeen() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
