/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Bucketable extends org.bukkit.entity.Entity {

    public boolean isFromBucket();

    public void setFromBucket(boolean arg0);

    public org.bukkit.inventory.ItemStack getBaseBucketItem();

    public org.bukkit.Sound getPickupSound();
}
