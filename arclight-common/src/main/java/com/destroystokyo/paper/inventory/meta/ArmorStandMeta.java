/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.inventory.meta;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ArmorStandMeta extends org.bukkit.inventory.meta.ItemMeta {

    public boolean isInvisible();

    public boolean hasNoBasePlate();

    public boolean shouldShowArms();

    public boolean isSmall();

    public boolean isMarker();

    public void setInvisible(boolean arg0);

    public void setNoBasePlate(boolean arg0);

    public void setShowArms(boolean arg0);

    public void setSmall(boolean arg0);

    public void setMarker(boolean arg0);
}
