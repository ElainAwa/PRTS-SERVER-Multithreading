/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import io.izzel.arclight.common.prts.papersupport.PaperVanillaArgumentProvider;
import io.papermc.paper.command.brigadier.argument.predicate.ItemStackPredicate;
import io.papermc.paper.command.brigadier.argument.range.DoubleRangeProvider;
import io.papermc.paper.command.brigadier.argument.range.IntegerRangeProvider;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.FinePositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.EntitySelectorArgumentResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import io.papermc.paper.entity.LookAnchor;
import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.TypedKey;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.Style;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;

import java.util.UUID;

/**
 * Loads the vanilla argument implementation through Paper's ServiceLoader hook.
 */
public final class ArclightVanillaArgumentProvider implements VanillaArgumentProvider {

    private final PaperVanillaArgumentProvider delegate = new PaperVanillaArgumentProvider();

    public ArclightVanillaArgumentProvider() {
    }

    @Override
    public ArgumentType<EntitySelectorArgumentResolver> entity() {
        return this.delegate.entity();
    }

    @Override
    public ArgumentType<PlayerSelectorArgumentResolver> player() {
        return this.delegate.player();
    }

    @Override
    public ArgumentType<EntitySelectorArgumentResolver> entities() {
        return this.delegate.entities();
    }

    @Override
    public ArgumentType<PlayerSelectorArgumentResolver> players() {
        return this.delegate.players();
    }

    @Override
    public ArgumentType<PlayerProfileListResolver> playerProfiles() {
        return this.delegate.playerProfiles();
    }

    @Override
    public ArgumentType<BlockPositionResolver> blockPosition() {
        return this.delegate.blockPosition();
    }

    @Override
    public ArgumentType<FinePositionResolver> finePosition(boolean centerIntegers) {
        return this.delegate.finePosition(centerIntegers);
    }

    @Override
    public ArgumentType<BlockState> blockState() {
        return this.delegate.blockState();
    }

    @Override
    public ArgumentType<ItemStack> itemStack() {
        return this.delegate.itemStack();
    }

    @Override
    public ArgumentType<ItemStackPredicate> itemStackPredicate() {
        return this.delegate.itemStackPredicate();
    }

    @Override
    public ArgumentType<NamedTextColor> namedColor() {
        return this.delegate.namedColor();
    }

    @Override
    public ArgumentType<Component> component() {
        return this.delegate.component();
    }

    @Override
    public ArgumentType<Style> style() {
        return this.delegate.style();
    }

    @Override
    public ArgumentType<SignedMessageResolver> signedMessage() {
        return this.delegate.signedMessage();
    }

    @Override
    public ArgumentType<DisplaySlot> scoreboardDisplaySlot() {
        return this.delegate.scoreboardDisplaySlot();
    }

    @Override
    public ArgumentType<NamespacedKey> namespacedKey() {
        return this.delegate.namespacedKey();
    }

    @Override
    public ArgumentType<Key> key() {
        return this.delegate.key();
    }

    @Override
    public ArgumentType<IntegerRangeProvider> integerRange() {
        return this.delegate.integerRange();
    }

    @Override
    public ArgumentType<DoubleRangeProvider> doubleRange() {
        return this.delegate.doubleRange();
    }

    @Override
    public ArgumentType<World> world() {
        return this.delegate.world();
    }

    @Override
    public ArgumentType<GameMode> gameMode() {
        return this.delegate.gameMode();
    }

    @Override
    public ArgumentType<HeightMap> heightMap() {
        return this.delegate.heightMap();
    }

    @Override
    public ArgumentType<UUID> uuid() {
        return this.delegate.uuid();
    }

    @Override
    public ArgumentType<Criteria> objectiveCriteria() {
        return this.delegate.objectiveCriteria();
    }

    @Override
    public ArgumentType<LookAnchor> entityAnchor() {
        return this.delegate.entityAnchor();
    }

    @Override
    public ArgumentType<Integer> time(int min) {
        return this.delegate.time(min);
    }

    @Override
    public ArgumentType<Mirror> templateMirror() {
        return this.delegate.templateMirror();
    }

    @Override
    public ArgumentType<StructureRotation> templateRotation() {
        return this.delegate.templateRotation();
    }

    @Override
    public <T> ArgumentType<TypedKey<T>> resourceKey(RegistryKey<T> registryKey) {
        return this.delegate.resourceKey(registryKey);
    }

    @Override
    public <T> ArgumentType<T> resource(RegistryKey<T> registryKey) {
        return this.delegate.resource(registryKey);
    }
}
