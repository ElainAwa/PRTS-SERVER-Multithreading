/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.craftbukkit.v.entity.CraftPolarBear;

public final class PaperPolarBears {

    private PaperPolarBears() {
    }

    public static boolean isStanding(CraftPolarBear bear) {
        return bear.getHandle().isStanding();
    }

    public static void setStanding(CraftPolarBear bear, boolean standing) {
        bear.getHandle().setStanding(standing);
    }
}
