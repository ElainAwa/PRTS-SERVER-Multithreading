/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.frog.TadpoleBridge;
import org.bukkit.craftbukkit.v.entity.CraftTadpole;

public final class PaperTadpoles {

    private PaperTadpoles() {
    }

    public static boolean getAgeLock(CraftTadpole tadpole) {
        return ((TadpoleBridge) tadpole.getHandle()).bridge$getAgeLock();
    }

    public static void setAgeLock(CraftTadpole tadpole, boolean ageLocked) {
        ((TadpoleBridge) tadpole.getHandle()).bridge$setAgeLock(ageLocked);
    }
}
