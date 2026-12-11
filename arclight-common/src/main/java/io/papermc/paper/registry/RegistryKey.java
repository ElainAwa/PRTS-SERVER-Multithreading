/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

import net.kyori.adventure.key.Keyed;
import net.minecraft.core.registries.Registries;
import org.bukkit.Art;
import org.bukkit.Fluid;
import org.bukkit.GameEvent;
import org.bukkit.JukeboxSong;
import org.bukkit.MusicInstrument;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockType;
import org.bukkit.block.banner.PatternType;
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

/**
 * Names a Bukkit registry the server already exposes. The key is that registry's existing key.
 */
public interface RegistryKey<T> extends Keyed {
    RegistryKey<GameEvent> GAME_EVENT = RegistryKeyImpl.of(Registries.GAME_EVENT);
    RegistryKey<StructureType> STRUCTURE_TYPE = RegistryKeyImpl.of(Registries.STRUCTURE_TYPE);
    RegistryKey<MusicInstrument> INSTRUMENT = RegistryKeyImpl.of(Registries.INSTRUMENT);
    RegistryKey<PotionEffectType> MOB_EFFECT = RegistryKeyImpl.of(Registries.MOB_EFFECT);
    RegistryKey<BlockType> BLOCK = RegistryKeyImpl.of(Registries.BLOCK);
    RegistryKey<ItemType> ITEM = RegistryKeyImpl.of(Registries.ITEM);
    RegistryKey<Cat.Type> CAT_VARIANT = RegistryKeyImpl.of(Registries.CAT_VARIANT);
    RegistryKey<Frog.Variant> FROG_VARIANT = RegistryKeyImpl.of(Registries.FROG_VARIANT);
    RegistryKey<Villager.Profession> VILLAGER_PROFESSION = RegistryKeyImpl.of(Registries.VILLAGER_PROFESSION);
    RegistryKey<Villager.Type> VILLAGER_TYPE = RegistryKeyImpl.of(Registries.VILLAGER_TYPE);
    RegistryKey<MapCursor.Type> MAP_DECORATION_TYPE = RegistryKeyImpl.of(Registries.MAP_DECORATION_TYPE);
    RegistryKey<MenuType> MENU = RegistryKeyImpl.of(Registries.MENU);
    RegistryKey<Biome> BIOME = RegistryKeyImpl.of(Registries.BIOME);
    RegistryKey<Structure> STRUCTURE = RegistryKeyImpl.of(Registries.STRUCTURE);
    RegistryKey<TrimMaterial> TRIM_MATERIAL = RegistryKeyImpl.of(Registries.TRIM_MATERIAL);
    RegistryKey<TrimPattern> TRIM_PATTERN = RegistryKeyImpl.of(Registries.TRIM_PATTERN);
    RegistryKey<DamageType> DAMAGE_TYPE = RegistryKeyImpl.of(Registries.DAMAGE_TYPE);
    RegistryKey<Wolf.Variant> WOLF_VARIANT = RegistryKeyImpl.of(Registries.WOLF_VARIANT);
    RegistryKey<Enchantment> ENCHANTMENT = RegistryKeyImpl.of(Registries.ENCHANTMENT);
    RegistryKey<JukeboxSong> JUKEBOX_SONG = RegistryKeyImpl.of(Registries.JUKEBOX_SONG);
    RegistryKey<PatternType> BANNER_PATTERN = RegistryKeyImpl.of(Registries.BANNER_PATTERN);
    RegistryKey<Art> PAINTING_VARIANT = RegistryKeyImpl.of(Registries.PAINTING_VARIANT);
    RegistryKey<Attribute> ATTRIBUTE = RegistryKeyImpl.of(Registries.ATTRIBUTE);
    RegistryKey<EntityType> ENTITY_TYPE = RegistryKeyImpl.of(Registries.ENTITY_TYPE);
    RegistryKey<Particle> PARTICLE_TYPE = RegistryKeyImpl.of(Registries.PARTICLE_TYPE);
    RegistryKey<PotionType> POTION = RegistryKeyImpl.of(Registries.POTION);
    RegistryKey<Sound> SOUND_EVENT = RegistryKeyImpl.of(Registries.SOUND_EVENT);
    RegistryKey<MemoryKey<?>> MEMORY_MODULE_TYPE = RegistryKeyImpl.of(Registries.MEMORY_MODULE_TYPE);
    RegistryKey<Fluid> FLUID = RegistryKeyImpl.of(Registries.FLUID);
}
