/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftBlockEntityStateBridge;
import io.izzel.arclight.common.bridge.core.tileentity.SculkCatalystListenerBridge;
import io.papermc.paper.math.Position;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import org.bukkit.craftbukkit.v.CraftLootTable;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBanner;
import org.bukkit.craftbukkit.v.block.CraftBeehive;
import org.bukkit.craftbukkit.v.block.CraftBlockEntityState;
import org.bukkit.craftbukkit.v.block.CraftCommandBlock;
import org.bukkit.craftbukkit.v.block.CraftContainer;
import org.bukkit.craftbukkit.v.block.CraftDecoratedPot;
import org.bukkit.craftbukkit.v.block.CraftEnchantingTable;
import org.bukkit.craftbukkit.v.block.CraftSculkCatalyst;
import org.bukkit.loot.LootTable;

public final class PaperNamedBlocks {

    private PaperNamedBlocks() {
    }

    public static Component bannerName(CraftBanner banner) {
        BannerBlockEntity snapshot = (BannerBlockEntity) snapshot(banner);
        return snapshot.getCustomName() == null ? null : PaperAdventure.toAdventure(snapshot.getCustomName());
    }

    public static void bannerName(CraftBanner banner, Component customName) {
        ((BannerBlockEntity) snapshot(banner)).name = customName == null ? null : PaperAdventure.toVanilla(customName);
    }

    public static Component containerName(CraftContainer<?> container) {
        BaseContainerBlockEntity snapshot = (BaseContainerBlockEntity) snapshot(container);
        return snapshot.name == null ? null : PaperAdventure.toAdventure(snapshot.getCustomName());
    }

    public static void containerName(CraftContainer<?> container, Component customName) {
        ((BaseContainerBlockEntity) snapshot(container)).name =
            customName == null ? null : PaperAdventure.toVanilla(customName);
    }

    public static Component commandName(CraftCommandBlock commandBlock) {
        CommandBlockEntity snapshot = (CommandBlockEntity) snapshot(commandBlock);
        return PaperAdventure.toAdventure(snapshot.getCommandBlock().getName());
    }

    public static void commandName(CraftCommandBlock commandBlock, Component name) {
        CommandBlockEntity snapshot = (CommandBlockEntity) snapshot(commandBlock);
        snapshot.getCommandBlock().setCustomName(
            name == null ? net.minecraft.network.chat.Component.literal("@") : PaperAdventure.toVanilla(name)
        );
    }

    public static Component enchantingName(CraftEnchantingTable table) {
        EnchantingTableBlockEntity snapshot = (EnchantingTableBlockEntity) snapshot(table);
        return snapshot.hasCustomName() ? PaperAdventure.toAdventure(snapshot.getCustomName()) : null;
    }

    public static void enchantingName(CraftEnchantingTable table, Component customName) {
        EnchantingTableBlockEntity snapshot = (EnchantingTableBlockEntity) snapshot(table);
        snapshot.setCustomName(customName == null ? null : PaperAdventure.toVanilla(customName));
    }

    public static void clearBees(CraftBeehive beehive) {
        ((BeehiveBlockEntity) snapshot(beehive)).stored.clear();
    }

    public static void setPotLootTable(CraftDecoratedPot pot, LootTable table, long seed) {
        DecoratedPotBlockEntity snapshot = (DecoratedPotBlockEntity) snapshot(pot);
        snapshot.setLootTable(CraftLootTable.bukkitToMinecraft(table));
        snapshot.setLootTableSeed(seed);
    }

    public static void bloom(CraftSculkCatalyst catalyst, Position position, int charge) {
        Preconditions.checkNotNull(position);
        Preconditions.checkState(catalyst.isPlaced(), "The blockState must be placed to call this method");
        SculkCatalystBlockEntity tile = (SculkCatalystBlockEntity) tile(catalyst);
        ServerLevel level = ((CraftWorld) catalyst.getWorld()).getHandle();
        ((SculkCatalystListenerBridge) tile.getListener()).bridge$bloom(
            level,
            tile.getBlockPos(),
            tile.getBlockState(),
            level.getRandom()
        );
        tile.getListener().getSculkSpreader().addCursors(
            new BlockPos(position.blockX(), position.blockY(), position.blockZ()),
            charge
        );
    }

    private static BlockEntity snapshot(CraftBlockEntityState<?> state) {
        return ((CraftBlockEntityStateBridge) state).bridge$getSnapshot();
    }

    private static BlockEntity tile(CraftBlockEntityState<?> state) {
        return ((CraftBlockEntityStateBridge) state).bridge$getTileEntity();
    }
}
