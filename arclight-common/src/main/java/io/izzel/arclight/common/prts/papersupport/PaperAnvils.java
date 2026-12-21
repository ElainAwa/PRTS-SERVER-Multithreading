/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.world.inventory.AnvilMenuBridge;
import org.bukkit.craftbukkit.v.inventory.view.CraftAnvilView;

public final class PaperAnvils {

    private PaperAnvils() {
    }

    public static boolean bypassesEnchantmentLevelRestriction(CraftAnvilView view) {
        return ((AnvilMenuBridge) view.getHandle()).bridge$bypassesEnchantmentLevelRestriction();
    }

    public static void bypassEnchantmentLevelRestriction(CraftAnvilView view, boolean bypass) {
        ((AnvilMenuBridge) view.getHandle()).bridge$setBypassEnchantmentLevelRestriction(bypass);
    }
}
