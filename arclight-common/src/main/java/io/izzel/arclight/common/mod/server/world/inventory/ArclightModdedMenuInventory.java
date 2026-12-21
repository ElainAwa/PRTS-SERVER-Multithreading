package io.izzel.arclight.common.mod.server.world.inventory;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.papersupport.PaperInventories;
import net.minecraft.world.Container;
import org.bukkit.craftbukkit.v.inventory.CraftInventory;
import org.bukkit.inventory.ItemStack;

public class ArclightModdedMenuInventory extends CraftInventory {
    public ArclightModdedMenuInventory(Container inventory) {
        super(inventory);
    }

    @Override
    public void setContents(ItemStack[] items) {
        ArclightServer.LOGGER.debug("Overriding content for a modded container menu inventory");
        super.setContents(items);
    }

    @Override
    public void clear() {
        ArclightServer.LOGGER.debug("Clearing everything for a modded container menu inventory");
        super.clear();
    }

    @Override
    public int close() {
        return PaperInventories.close(this);
    }

    @Override
    public org.bukkit.inventory.InventoryHolder getHolder(boolean useSnapshot) {
        // Craft block entities on this server do not expose a snapshot holder.
        return this.getHolder();
    }

    @Override
    public java.util.HashMap<java.lang.Integer, org.bukkit.inventory.ItemStack> removeItemAnySlot(
        org.bukkit.inventory.ItemStack... arg0) {
        return PaperInventories.removeItemAnySlot(this, arg0);
    }
}
