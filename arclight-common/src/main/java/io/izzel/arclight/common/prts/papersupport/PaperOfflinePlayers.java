/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.persistence.PersistentDataContainerView;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.bukkit.craftbukkit.v.CraftOfflinePlayer;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataTypeRegistry;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

public final class PaperOfflinePlayers {

    private static final CraftPersistentDataTypeRegistry REGISTRY = new CraftPersistentDataTypeRegistry();

    private PaperOfflinePlayers() {
    }

    public static PersistentDataContainerView persistentDataContainer(CraftOfflinePlayer player, File dataFile) {
        Player online = player.getPlayer();
        if (online != null) {
            return online.getPersistentDataContainer();
        }
        CraftPersistentDataContainer container = new CraftPersistentDataContainer(REGISTRY);
        CompoundTag data = readData(dataFile);
        if (data != null && data.contains("BukkitValues")) {
            container.putAll(data.getCompound("BukkitValues"));
        }
        return container;
    }

    private static CompoundTag readData(File dataFile) {
        if (dataFile == null || !dataFile.isFile()) {
            return null;
        }
        try (FileInputStream input = new FileInputStream(dataFile)) {
            return NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
        } catch (IOException ignored) {
            return null;
        }
    }
}
