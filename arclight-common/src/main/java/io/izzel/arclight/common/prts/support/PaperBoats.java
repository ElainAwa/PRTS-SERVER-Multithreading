/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftBoat;
import org.bukkit.craftbukkit.v.util.CraftMagicNumbers;

public final class PaperBoats {

    private PaperBoats() {
    }

    public static Material getBoatMaterial(CraftBoat boat) {
        return CraftMagicNumbers.getMaterial(boat.getHandle().getDropItem());
    }
}
