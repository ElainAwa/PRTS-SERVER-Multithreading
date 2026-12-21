package io.izzel.arclight.common.mod.server.world.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperAnvils;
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
        PaperAnvils.bypassEnchantmentLevelRestriction(this, bypass);
    }

    @Override
    public boolean bypassesEnchantmentLevelRestriction() {
        return PaperAnvils.bypassesEnchantmentLevelRestriction(this);
    }
}
