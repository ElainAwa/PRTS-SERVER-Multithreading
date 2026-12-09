/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.ban;

import org.bukkit.ban.IpBanList;
import org.bukkit.ban.ProfileBanList;

/**
 * The kind of ban list a plugin asks for.
 */
public interface BanListType<T> {

    BanListType<IpBanList> IP = new BanListTypeImpl<>(IpBanList.class);

    BanListType<ProfileBanList> PROFILE = new BanListTypeImpl<>(ProfileBanList.class);

    Class<T> typeClass();
}
