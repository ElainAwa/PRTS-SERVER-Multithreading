/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftMinecart;
import org.bukkit.craftbukkit.v.util.CraftMagicNumbers;

public final class PaperMinecarts {

    private PaperMinecarts() {
    }

    public static Material getMinecartMaterial(CraftMinecart minecart) {
        return CraftMagicNumbers.getMaterial(minecart.getHandle().getPickResult().getItem());
    }
}
