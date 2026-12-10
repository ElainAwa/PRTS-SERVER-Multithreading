/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RegistryKey<T> extends net.kyori.adventure.key.Keyed {
    io.papermc.paper.registry.RegistryKey<org.bukkit.GameEvent> GAME_EVENT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.generator.structure.StructureType> STRUCTURE_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.MusicInstrument> INSTRUMENT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.potion.PotionEffectType> MOB_EFFECT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.block.BlockType> BLOCK = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.inventory.ItemType> ITEM = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.Cat.Type> CAT_VARIANT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.Frog.Variant> FROG_VARIANT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.Villager.Profession> VILLAGER_PROFESSION = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.Villager.Type> VILLAGER_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.map.MapCursor.Type> MAP_DECORATION_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.inventory.MenuType> MENU = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.block.Biome> BIOME = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.generator.structure.Structure> STRUCTURE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.inventory.meta.trim.TrimMaterial> TRIM_MATERIAL = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.inventory.meta.trim.TrimPattern> TRIM_PATTERN = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.damage.DamageType> DAMAGE_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.Wolf.Variant> WOLF_VARIANT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.enchantments.Enchantment> ENCHANTMENT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.JukeboxSong> JUKEBOX_SONG = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.block.banner.PatternType> BANNER_PATTERN = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.Art> PAINTING_VARIANT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.attribute.Attribute> ATTRIBUTE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.EntityType> ENTITY_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.Particle> PARTICLE_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.potion.PotionType> POTION = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.Sound> SOUND_EVENT = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.entity.memory.MemoryKey<?>> MEMORY_MODULE_TYPE = null;
    io.papermc.paper.registry.RegistryKey<org.bukkit.Fluid> FLUID = null;
}
