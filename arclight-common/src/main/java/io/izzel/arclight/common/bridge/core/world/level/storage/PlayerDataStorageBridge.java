package io.izzel.arclight.common.bridge.core.world.level.storage;

import java.io.File;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

public interface PlayerDataStorageBridge {

    File bridge$getPlayerDir();

    CompoundTag bridge$getPlayerData(String uuid);

    /**
     * Platform hook fired after loading a player's saved NBT, restoring NeoForge's
     * PlayerEvent.LoadFromFile dispatch lost when Arclight replaces PlayerDataStorage.load(Player).
     */
    default void bridge$platform$firePlayerLoadingEvent(Player player, File playerDir, String uuid) {
    }
}
