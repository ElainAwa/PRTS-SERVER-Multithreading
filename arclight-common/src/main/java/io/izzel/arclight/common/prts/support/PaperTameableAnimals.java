/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import java.util.UUID;
import org.bukkit.craftbukkit.v.entity.CraftTameableAnimal;

public final class PaperTameableAnimals {

    private PaperTameableAnimals() {
    }

    public static UUID getOwnerUniqueId(CraftTameableAnimal animal) {
        return animal.getOwnerUUID();
    }
}
