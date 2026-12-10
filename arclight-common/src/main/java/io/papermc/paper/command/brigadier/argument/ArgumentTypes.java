/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class ArgumentTypes {

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver> entity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver> entities() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver> player() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver> players() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver> playerProfiles() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver> blockPosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver> finePosition() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver> finePosition(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.BlockState> blockState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.inventory.ItemStack> itemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.predicate.ItemStackPredicate> itemPredicate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.format.NamedTextColor> namedColor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.Component> component() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.text.format.Style> style() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.SignedMessageResolver> signedMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.scoreboard.DisplaySlot> scoreboardDisplaySlot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.NamespacedKey> namespacedKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<net.kyori.adventure.key.Key> key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.range.IntegerRangeProvider> integerRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.command.brigadier.argument.range.DoubleRangeProvider> doubleRange() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.World> world() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.GameMode> gameMode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.HeightMap> heightMap() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<java.util.UUID> uuid() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.scoreboard.Criteria> objectiveCriteria() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.entity.LookAnchor> entityAnchor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<java.lang.Integer> time() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<java.lang.Integer> time(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.structure.Mirror> templateMirror() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static com.mojang.brigadier.arguments.ArgumentType<org.bukkit.block.structure.StructureRotation> templateRotation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> com.mojang.brigadier.arguments.ArgumentType<T> resource(io.papermc.paper.registry.RegistryKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> com.mojang.brigadier.arguments.ArgumentType<io.papermc.paper.registry.TypedKey<T>> resourceKey(io.papermc.paper.registry.RegistryKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private ArgumentTypes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
