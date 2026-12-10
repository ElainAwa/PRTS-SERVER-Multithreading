/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Shearable extends org.bukkit.entity.Entity {

    public default void shear() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void shear(net.kyori.adventure.sound.Sound.Source arg0);

    public boolean readyToBeSheared();
}
