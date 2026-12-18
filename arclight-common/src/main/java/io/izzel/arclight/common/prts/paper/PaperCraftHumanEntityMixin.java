/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Ported from the FeudalKings fork of Arclight, commit a349fffb97b9678b20b65a0eb1f290cc7912606f; see THIRD-PARTY.md. */
package io.izzel.arclight.common.prts.paper;

import io.izzel.arclight.common.bridge.core.world.inventory.AbstractContainerMenuBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.inventory.InventoryView;
import org.spongepowered.asm.mixin.Mixin;

import java.lang.reflect.Field;

// Opens the vanilla menu of the addressed work block and returns the Bukkit view.
@Mixin(value = CraftHumanEntity.class, remap = false)
public abstract class PaperCraftHumanEntityMixin {

    public InventoryView openAnvil(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.ANVIL);
    }

    public InventoryView openCartographyTable(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.CARTOGRAPHY_TABLE);
    }

    public InventoryView openGrindstone(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.GRINDSTONE);
    }

    public InventoryView openLoom(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.LOOM);
    }

    public InventoryView openSmithingTable(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.SMITHING_TABLE);
    }

    public InventoryView openStonecutter(Location location, boolean force) {
        return this.paper$openInventory(location, force, Material.STONECUTTER);
    }

    private InventoryView paper$openInventory(Location location, boolean force, Material material) {
        org.spigotmc.AsyncCatcher.catchOp("open" + material);
        CraftHumanEntity self = (CraftHumanEntity) (Object) this;
        if (!(self.getHandle() instanceof ServerPlayer handle)) {
            return null;
        }
        Location target = location == null ? self.getLocation() : location;
        if (!force && target.getBlock().getType() != material) {
            return null;
        }
        Block block = switch (material) {
            case ANVIL -> Blocks.ANVIL;
            case CARTOGRAPHY_TABLE -> Blocks.CARTOGRAPHY_TABLE;
            case GRINDSTONE -> Blocks.GRINDSTONE;
            case LOOM -> Blocks.LOOM;
            case SMITHING_TABLE -> Blocks.SMITHING_TABLE;
            case STONECUTTER -> Blocks.STONECUTTER;
            default -> throw new IllegalArgumentException("Unsupported inventory block: " + material);
        };
        BlockPos position = new BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ());
        MenuProvider provider = ((PaperBlockMenuProviderInvoker) block)
            .paper$getMenuProvider(handle.level().getBlockState(position), handle.level(), position);
        handle.openMenu(provider);
        paper$setCheckReachable(handle, !force);
        return ((AbstractContainerMenuBridge) handle.containerMenu).bridge$getBukkitView();
    }

    private static void paper$setCheckReachable(ServerPlayer handle, boolean checkReachable) {
        try {
            Field field = handle.containerMenu.getClass().getField("checkReachable");
            field.setBoolean(handle.containerMenu, checkReachable);
        } catch (Throwable ignored) {
            // Field contributed by the platform container-menu patch; when missing or unresolvable
            // on a modded menu, keep its default reachability check.
        }
    }
}
