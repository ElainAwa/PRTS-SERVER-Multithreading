/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.v.CraftGameEvent;
import org.bukkit.craftbukkit.v.CraftMusicInstrument;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.generator.structure.CraftStructure;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;

public final class PaperKeyedApis {

    private PaperKeyedApis() {
    }

    public static int gameEventRange(CraftGameEvent event) {
        return event.getHandle().notificationRadius();
    }

    public static int gameEventVibrationLevel(CraftGameEvent event) {
        return VibrationSystem.getGameEventFrequency(
            BuiltInRegistries.GAME_EVENT.wrapAsHolder(event.getHandle())
        );
    }

    public static NamespacedKey musicInstrumentKey(CraftMusicInstrument instrument) {
        ResourceLocation key = BuiltInRegistries.INSTRUMENT.getKey(instrument.getHandle());
        return CraftNamespacedKey.fromMinecraft(key);
    }

    public static NamespacedKey structureKey(CraftStructure structure) {
        ResourceLocation key = ((CraftServer) Bukkit.getServer()).getServer().registryAccess()
            .registryOrThrow(Registries.STRUCTURE)
            .getKey(structure.getHandle());
        return CraftNamespacedKey.fromMinecraft(key);
    }
}
