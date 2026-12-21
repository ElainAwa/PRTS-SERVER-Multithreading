/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameEvent;
import org.bukkit.JukeboxSong;
import org.bukkit.Keyed;
import org.bukkit.MusicInstrument;
import org.bukkit.Registry;
import org.bukkit.Art;
import org.bukkit.Fluid;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockType;
import org.bukkit.block.banner.PatternType;
import org.bukkit.craftbukkit.v.CraftRegistry;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Cat;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Frog;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.memory.MemoryKey;
import org.bukkit.generator.structure.Structure;
import org.bukkit.generator.structure.StructureType;
import org.bukkit.inventory.ItemType;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.map.MapCursor;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;

// Paper Registry clinit asks RegistryAccess for Craft-backed registries. ServiceLoader loads this class.
public final class PaperRegistryAccess implements RegistryAccess {

    private static final Map<Key, Class<?>> TYPES = new HashMap<>();

    static {
        TYPES.put(RegistryKey.GAME_EVENT.key(), GameEvent.class);
        TYPES.put(RegistryKey.STRUCTURE_TYPE.key(), StructureType.class);
        TYPES.put(RegistryKey.INSTRUMENT.key(), MusicInstrument.class);
        TYPES.put(RegistryKey.MOB_EFFECT.key(), PotionEffectType.class);
        TYPES.put(RegistryKey.BLOCK.key(), BlockType.class);
        TYPES.put(RegistryKey.ITEM.key(), ItemType.class);
        TYPES.put(RegistryKey.CAT_VARIANT.key(), Cat.Type.class);
        TYPES.put(RegistryKey.FROG_VARIANT.key(), Frog.Variant.class);
        TYPES.put(RegistryKey.VILLAGER_PROFESSION.key(), Villager.Profession.class);
        TYPES.put(RegistryKey.VILLAGER_TYPE.key(), Villager.Type.class);
        TYPES.put(RegistryKey.MAP_DECORATION_TYPE.key(), MapCursor.Type.class);
        TYPES.put(RegistryKey.MENU.key(), MenuType.class);
        TYPES.put(RegistryKey.BIOME.key(), Biome.class);
        TYPES.put(RegistryKey.STRUCTURE.key(), Structure.class);
        TYPES.put(RegistryKey.TRIM_MATERIAL.key(), TrimMaterial.class);
        TYPES.put(RegistryKey.TRIM_PATTERN.key(), TrimPattern.class);
        TYPES.put(RegistryKey.DAMAGE_TYPE.key(), DamageType.class);
        TYPES.put(RegistryKey.WOLF_VARIANT.key(), Wolf.Variant.class);
        TYPES.put(RegistryKey.ENCHANTMENT.key(), Enchantment.class);
        TYPES.put(RegistryKey.JUKEBOX_SONG.key(), JukeboxSong.class);
        TYPES.put(RegistryKey.BANNER_PATTERN.key(), PatternType.class);
        TYPES.put(RegistryKey.PAINTING_VARIANT.key(), Art.class);
        TYPES.put(RegistryKey.ATTRIBUTE.key(), Attribute.class);
        TYPES.put(RegistryKey.ENTITY_TYPE.key(), EntityType.class);
        TYPES.put(RegistryKey.PARTICLE_TYPE.key(), Particle.class);
        TYPES.put(RegistryKey.POTION.key(), PotionType.class);
        TYPES.put(RegistryKey.SOUND_EVENT.key(), Sound.class);
        TYPES.put(RegistryKey.MEMORY_MODULE_TYPE.key(), MemoryKey.class);
        TYPES.put(RegistryKey.FLUID.key(), Fluid.class);
    }

    private final Map<Class<?>, Registry<?>> registries = new HashMap<>();

    public PaperRegistryAccess() {
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Keyed> Registry<T> getRegistry(Class<T> type) {
        Registry<?> cached = this.registries.get(type);
        if (cached != null) {
            return (Registry<T>) cached;
        }
        Registry<?> created = CraftRegistry.createRegistry(type, minecraftRegistries());
        if (created != null) {
            this.registries.put(type, created);
            return (Registry<T>) created;
        }
        return (Registry<T>) simpleRegistry(type);
    }

    @Override
    public <T extends Keyed> Registry<T> getRegistry(RegistryKey<T> registryKey) {
        Class<?> type = TYPES.get(registryKey.key());
        if (type == null) {
            throw new NoSuchElementException(registryKey + " is not a valid registry key");
        }
        @SuppressWarnings("unchecked")
        Registry<T> registry = getRegistry((Class<T>) type);
        if (registry == null) {
            throw new IllegalArgumentException(registryKey + " is not available yet");
        }
        return registry;
    }

    private static net.minecraft.core.RegistryAccess minecraftRegistries() {
        net.minecraft.core.RegistryAccess current = CraftRegistry.getMinecraftRegistry();
        if (current != null) {
            return current;
        }
        if (Bukkit.getServer() instanceof CraftServer craftServer) {
            return craftServer.getServer().registryAccess();
        }
        throw new IllegalStateException("Minecraft registries are not available yet");
    }

    private static Registry<?> simpleRegistry(Class<?> type) {
        if (type == Art.class) {
            return Registry.ART;
        }
        if (type == Attribute.class) {
            return Registry.ATTRIBUTE;
        }
        if (type == Biome.class) {
            return Registry.BIOME;
        }
        if (type == EntityType.class) {
            return Registry.ENTITY_TYPE;
        }
        if (type == Material.class) {
            return Registry.MATERIAL;
        }
        if (type == Particle.class) {
            return Registry.PARTICLE_TYPE;
        }
        if (type == PotionType.class) {
            return Registry.POTION;
        }
        if (type == Statistic.class) {
            return Registry.STATISTIC;
        }
        if (type == Sound.class) {
            return Registry.SOUNDS;
        }
        if (type == MemoryKey.class) {
            return Registry.MEMORY_MODULE_TYPE;
        }
        if (type == Fluid.class) {
            return Registry.FLUID;
        }
        return null;
    }
}
