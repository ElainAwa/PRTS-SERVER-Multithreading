/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface SchoolableFish extends org.bukkit.entity.Fish {

    public void startFollowing(io.papermc.paper.entity.SchoolableFish arg0);

    public void stopFollowing();

    public int getSchoolSize();

    public int getMaxSchoolSize();

    public io.papermc.paper.entity.SchoolableFish getSchoolLeader();
}
