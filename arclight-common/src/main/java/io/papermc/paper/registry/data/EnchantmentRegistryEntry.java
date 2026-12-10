/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.registry.data;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface EnchantmentRegistryEntry {

    public net.kyori.adventure.text.Component description();

    public io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> supportedItems();

    public io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> primaryItems();

    public int weight();

    public int maxLevel();

    public io.papermc.paper.registry.data.EnchantmentRegistryEntry.EnchantmentCost minimumCost();

    public io.papermc.paper.registry.data.EnchantmentRegistryEntry.EnchantmentCost maximumCost();

    public int anvilCost();

    public java.util.List<org.bukkit.inventory.EquipmentSlotGroup> activeSlots();

    public io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.enchantments.Enchantment> exclusiveWith();

    public interface EnchantmentCost {

        public int baseCost();

        public int additionalPerLevelCost();

        public static io.papermc.paper.registry.data.EnchantmentRegistryEntry.EnchantmentCost of(int arg0, int arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    public interface Builder extends io.papermc.paper.registry.data.EnchantmentRegistryEntry, io.papermc.paper.registry.RegistryBuilder<org.bukkit.enchantments.Enchantment> {

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder description(net.kyori.adventure.text.Component arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder supportedItems(io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder primaryItems(io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.inventory.ItemType> arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder weight(int arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder maxLevel(int arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder minimumCost(io.papermc.paper.registry.data.EnchantmentRegistryEntry.EnchantmentCost arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder maximumCost(io.papermc.paper.registry.data.EnchantmentRegistryEntry.EnchantmentCost arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder anvilCost(int arg0);

        public default io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder activeSlots(org.bukkit.inventory.EquipmentSlotGroup... arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder activeSlots(java.lang.Iterable<org.bukkit.inventory.EquipmentSlotGroup> arg0);

        public io.papermc.paper.registry.data.EnchantmentRegistryEntry.Builder exclusiveWith(io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.enchantments.Enchantment> arg0);
    }
}
