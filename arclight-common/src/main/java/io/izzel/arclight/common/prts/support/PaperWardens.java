/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.craftbukkit.v.entity.CraftWarden;

public final class PaperWardens {

    private PaperWardens() {
    }

    public static int getHighestAnger(CraftWarden warden) {
        return warden.getHandle().getAngerManagement().getActiveAnger(null);
    }
}
