package io.izzel.arclight.common.mod.server.world.inventory;

import net.minecraft.world.inventory.AnvilMenu;
import org.bukkit.craftbukkit.v.inventory.view.CraftAnvilView;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.AnvilInventory;

public class ArclightAnvilView extends CraftAnvilView {
    public ArclightAnvilView(HumanEntity player, AnvilInventory viewing, AnvilMenu container) {
        super(player, viewing, container);
    }

    @Override
    public void bypassEnchantmentLevelRestriction(boolean bypass) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean bypassesEnchantmentLevelRestriction() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
