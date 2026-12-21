/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.EndermiteBridge;
import org.bukkit.craftbukkit.v.entity.CraftEndermite;

public final class PaperEndermites {

    private PaperEndermites() {
    }

    public static int getLifetimeTicks(CraftEndermite mite) {
        return ((EndermiteBridge) mite.getHandle()).bridge$getLife();
    }

    public static void setLifetimeTicks(CraftEndermite mite, int ticks) {
        ((EndermiteBridge) mite.getHandle()).bridge$setLife(ticks);
    }
}
