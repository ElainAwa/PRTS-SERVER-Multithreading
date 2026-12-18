/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.ban.CraftProfileBanList.class, remap = false)
public abstract class Paperban_CraftProfileBanListMixin {

    public org.bukkit.BanEntry addBan(
            com.destroystokyo.paper.profile.PlayerProfile arg0,
            java.lang.String arg1,
            java.util.Date arg2,
            java.lang.String arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
