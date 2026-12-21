/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.craftbukkit.v.entity.CraftEnderDragonPart;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.event.entity.EntityRegainHealthEvent;

public final class PaperEnderDragonParts {

    private PaperEnderDragonParts() {
    }

    public static void heal(CraftEnderDragonPart part, double amount, EntityRegainHealthEvent.RegainReason reason) {
        PaperLivingEntities.heal((CraftLivingEntity) part.getParent(), amount, reason);
    }
}
