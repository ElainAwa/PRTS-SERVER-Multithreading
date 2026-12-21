/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.craftbukkit.v.entity.CraftFireball;
import org.bukkit.util.Vector;

public final class PaperFireballs {

    private PaperFireballs() {
    }

    public static Vector getPower(CraftFireball fireball) {
        return fireball.getAcceleration();
    }

    public static void setPower(CraftFireball fireball, Vector power) {
        fireball.setAcceleration(power);
    }
}
