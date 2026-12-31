package io.izzel.arclight.neoforge.mixin.core.world.level.storage;

import io.izzel.arclight.common.bridge.core.world.level.storage.PlayerDataStorageBridge;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;

import java.io.File;

@Mixin(PlayerDataStorage.class)
public abstract class PlayerDataStorageMixin_NeoForge implements PlayerDataStorageBridge {

    @Override
    public void bridge$platform$firePlayerLoadingEvent(Player player, File playerDir, String uuid) {
        EventHooks.firePlayerLoadingEvent(player, playerDir, uuid);
    }
}
