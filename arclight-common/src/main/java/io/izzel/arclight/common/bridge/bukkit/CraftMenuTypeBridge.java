/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.bukkit;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.InventoryView;

public interface CraftMenuTypeBridge {

    default InventoryView bridge$create(HumanEntity player, Component title) {
        throw new AssertionError();
    }
}
