/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
interface VanillaArgumentProvider {
    java.util.Optional<io.papermc.paper.command.brigadier.argument.VanillaArgumentProvider> PROVIDER = null;

    public static io.papermc.paper.command.brigadier.argument.VanillaArgumentProvider provider() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver> entity();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver> player();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver> entities();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver> players();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver> playerProfiles();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver> blockPosition();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver> finePosition(boolean arg0);

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.BlockState> blockState();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.inventory.ItemStack> itemStack();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.predicate.ItemStackPredicate> itemStackPredicate();

    public com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.format.NamedTextColor> namedColor();

    public com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.Component> component();

    public com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.format.Style> style();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.SignedMessageResolver> signedMessage();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.scoreboard.DisplaySlot> scoreboardDisplaySlot();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.NamespacedKey> namespacedKey();

    public com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.key.Key> key();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.range.IntegerRangeProvider> integerRange();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.range.DoubleRangeProvider> doubleRange();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.World> world();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.GameMode> gameMode();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.HeightMap> heightMap();

    public com.mojang.brigadier.arguments.ArgumentType<java.util.UUID> uuid();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.scoreboard.Criteria> objectiveCriteria();

    public com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.entity.LookAnchor> entityAnchor();

    public com.mojang.brigadier.arguments.ArgumentType<java.lang.Integer> time(int arg0);

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.structure.Mirror> templateMirror();

    public com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.structure.StructureRotation> templateRotation();

    public <T> com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.registry.TypedKey<T>> resourceKey(io.papermc.paper.registry.RegistryKey<T> arg0);

    public <T> com.mojang.brigadier.arguments.ArgumentType<T> resource(io.papermc.paper.registry.RegistryKey<T> arg0);
}
