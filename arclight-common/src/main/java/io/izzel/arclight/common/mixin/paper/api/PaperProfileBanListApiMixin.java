/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.ban.ProfileBanList.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.ban.ProfileBanList.class, remap = false)
public interface PaperProfileBanListApiMixin {

    public default org.bukkit.BanEntry<com.destroystokyo.paper.profile.PlayerProfile> addBan(
            com.destroystokyo.paper.profile.PlayerProfile arg0, java.lang.String arg1, java.util.Date arg2, java.lang.String arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <E extends org.bukkit.BanEntry<? super com.destroystokyo.paper.profile.PlayerProfile>> E getBanEntry(
            org.bukkit.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isBanned(org.bukkit.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void pardon(org.bukkit.profile.PlayerProfile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <E extends org.bukkit.BanEntry<? super com.destroystokyo.paper.profile.PlayerProfile>> E addBan(
            org.bukkit.profile.PlayerProfile arg0, java.lang.String arg1, java.time.Instant arg2, java.lang.String arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <E extends org.bukkit.BanEntry<? super com.destroystokyo.paper.profile.PlayerProfile>> E addBan(
            org.bukkit.profile.PlayerProfile arg0, java.lang.String arg1, java.time.Duration arg2, java.lang.String arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
